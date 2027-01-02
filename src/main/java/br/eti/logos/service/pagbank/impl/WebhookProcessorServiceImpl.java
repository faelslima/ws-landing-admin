package br.eti.logos.service.pagbank.impl;

import br.eti.logos.core.util.MoneyUtil;
import br.eti.logos.dto.pagbank.InvoicesListDto;
import br.eti.logos.dto.pagbank.PagBankSubscriptionResponseDto;
import br.eti.logos.dto.saga.LicenseReactivationEvent;
import br.eti.logos.dto.saga.LicenseSuspensionEvent;
import br.eti.logos.entity.landing.Assinatura;
import br.eti.logos.entity.landing.Licenca;
import br.eti.logos.entity.landing.Pagamento;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Caching;
import br.eti.logos.entity.landing.WebhookEvent;
import br.eti.logos.enums.*;
import br.eti.logos.repository.*;
import br.eti.logos.service.email.EmailService;
import br.eti.logos.service.licenca.VigenciaLicenca;
import br.eti.logos.service.onboarding.CheckoutRetryService;
import br.eti.logos.service.onboarding.OnboardingService;
import br.eti.logos.service.onboarding.ProvisionamentoService;
import br.eti.logos.service.pagbank.WebhookProcessorService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.codec.digest.DigestUtils;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class WebhookProcessorServiceImpl implements WebhookProcessorService {

    private final WebhookEventRepository webhookEventRepository;
    private final AssinaturaRepository assinaturaRepository;
    private final LicencaRepository licencaRepository;
    private final PagamentoRepository pagamentoRepository;
    private final LeadRepository leadRepository;
    private final OnboardingService onboardingService;
    private final CheckoutRetryService checkoutRetryService;
    private final ProvisionamentoService provisionamentoService;
    private final EmailService emailService;
    private final RabbitTemplate rabbitTemplate;
    private final ObjectMapper objectMapper;
    private final br.eti.logos.service.pagbank.PagBankService pagBankService;
    private final VigenciaLicenca vigenciaLicenca;
    private final IgrejaRepository igrejaRepository;

    @Value("${rabbitmq.landing.exchange}")
    private String exchange;

    @Value("${rabbitmq.landing.subscription.webhook.routing.key}")
    private String webhookRoutingKey;

    @Value("${rabbitmq.landing.saga.license.suspension.routing.key}")
    private String sagaLicenseSuspensionRoutingKey;

    @Value("${rabbitmq.landing.saga.license.reactivation.routing.key}")
    private String sagaLicenseReactivationRoutingKey;

    @Value("${app.landing.url:https://site.i12.app.br}")
    private String landingUrl;

    @Override
    @Transactional
    public void processarWebhook(String payloadSignature, String payload) {
        // Validação de assinatura desabilitada: PagBank usa x-payload-signature em recorrências
        // mas a feature ainda não tem documentação pública — reativar quando estabilizar.
        // Algoritmo previsto: SHA-256(pagbankToken + "-" + payload) vs x-payload-signature.

        // Idempotency check via PostgreSQL
        var payloadHash = DigestUtils.sha256Hex(payload);
        if (webhookEventRepository.existsByPayloadHash(payloadHash)) {
            log.info("Webhook duplicado ignorado: {}", payloadHash.substring(0, 12));
            return;
        }

        try {
            var event = WebhookEvent.builder()
                    .payload(payload)
                    .payloadHash(payloadHash)
                    .tipo(detectarTipoEvento(payload))
                    .processado(false)
                    .build();
            webhookEventRepository.save(event);

            // rabbitTemplate usa Jackson2JsonMessageConverter — convertAndSend(String) serializaria
            // o payload (que já é JSON) como uma string JSON escapada. Envia os bytes crus via send().
            var message = org.springframework.amqp.core.MessageBuilder
                    .withBody(payload.getBytes(java.nio.charset.StandardCharsets.UTF_8))
                    .setContentType(org.springframework.amqp.core.MessageProperties.CONTENT_TYPE_JSON)
                    .build();
            rabbitTemplate.send(exchange, webhookRoutingKey, message);
            log.info("Webhook recebido e enfileirado: tipo={}", event.getTipo());
        } catch (Exception e) {
            log.info("Webhook duplicado ignorado (race condition): {}", payloadHash.substring(0, 12));
        }
    }

    @Override
    @Transactional
    @Caching(evict = {
        @CacheEvict(value = "leads", allEntries = true),
        @CacheEvict(value = "licencas", allEntries = true),
        @CacheEvict(value = "dashboard", allEntries = true)
    })
    public void processarEventoAsync(String payload) {
        try {
            var json = objectMapper.readTree(payload);
            var tipo = detectarTipoEvento(payload);

            switch (tipo) {
                case SUBSCRIPTION_INITIAL, SUBSCRIPTION_ACTIVATED -> processarSubscriptionActivated(json);
                case SUBSCRIPTION_CANCELED, SUBSCRIPTION_EXPIRED -> processarSubscriptionCanceled(json);
                case SUBSCRIPTION_SUSPENDED -> processarSubscriptionSuspended(json);
                case SUBSCRIPTION_RECURRENCE -> processarSubscriptionRecurrence(json);
                case INVOICE_CREATED -> processarInvoiceCreated(json);
                case INVOICE_PAID -> processarInvoicePaid(json);
                case INVOICE_OVERDUE -> processarInvoiceOverdue(json);
                case INVOICE_REFUNDED, REFUND_CREATED -> processarInvoiceRefunded(json);
                default -> log.info("Evento não tratado: {}", tipo);
            }

            var payloadHash = DigestUtils.sha256Hex(payload);
            webhookEventRepository.findByPayloadHash(payloadHash).ifPresent(event -> {
                event.setProcessado(true);
                event.setProcessadoEm(OffsetDateTime.now());
                webhookEventRepository.save(event);
            });

        } catch (Exception e) {
            log.error("Erro ao processar webhook: {}", e.getMessage(), e);
            var payloadHash = DigestUtils.sha256Hex(payload);
            webhookEventRepository.findByPayloadHash(payloadHash).ifPresent(event -> {
                event.setErroProcessamento(e.getMessage());
                webhookEventRepository.save(event);
            });
            throw new RuntimeException("Falha no processamento do webhook", e);
        }
    }

    // Os avisos do PagBank chegam sem prova de origem: o conteúdo serve só para saber o que consultar.
    // Liberar, bloquear ou registrar valor depende sempre do que a API do PagBank responder.
    private PagBankSubscriptionResponseDto consultarNoPagBank(String subscriptionId) {
        var resposta = pagBankService.buscarAssinaturaPorId(subscriptionId);
        if (resposta == null || resposta.getStatus() == null) {
            throw new IllegalStateException("PagBank não informou a situação da assinatura " + subscriptionId);
        }
        return resposta;
    }

    private Optional<InvoicesListDto.InvoiceDetail> consultarFatura(String subscriptionId, String invoiceId) {
        var resposta = pagBankService.listarFaturasAdmin(subscriptionId);
        if (resposta == null || resposta.getInvoices() == null) return Optional.empty();
        return resposta.getInvoices().stream().filter(f -> invoiceId.equals(f.getId())).findFirst();
    }

    private boolean confirmaSituacao(String subscriptionId, String... esperadas) {
        var real = consultarNoPagBank(subscriptionId).getStatus();
        if (Arrays.stream(esperadas).anyMatch(real::equalsIgnoreCase)) return true;
        log.warn("Aviso ignorado: subscription {} está {} no PagBank, não {}", subscriptionId, real, String.join("/", esperadas));
        return false;
    }

    /** Numa nova tentativa, a licença antiga e a nova são da mesma igreja: encerrar a antiga não bloqueia a igreja. */
    private boolean igrejaTemOutraLicenca(Licenca licenca) {
        return licencaRepository.existsByIgrejaIdAndIdNotAndStatusIn(licenca.getIgrejaId(), licenca.getId(),
                List.of(LicencaStatusEnum.ATIVA, LicencaStatusEnum.TRIAL));
    }

    private static BigDecimal valorDaFatura(InvoicesListDto.InvoiceDetail fatura) {
        var centavos = fatura.getAmount() != null ? fatura.getAmount().getValue() : null;
        return MoneyUtil.centavosParaReais(centavos != null ? centavos : 0);
    }

    private void processarSubscriptionActivated(JsonNode json) {
        var resource = json.has("resource") ? json.path("resource") : json;
        var subscriptionId = resource.path("id").asText();

        // Pode não existir ainda: o PagBank avisa antes de o checkout gravar. Nesse caso o próprio checkout
        // lê a fatura e, se ela ainda não tiver resposta, o AssinaturaScheduler confere depois.
        assinaturaRepository.travarPorSubscriptionId(subscriptionId).ifPresentOrElse(
                this::conferirPagamentoInicial,
                () -> log.info("Aviso da subscription {} sem assinatura gravada — tratado pelo checkout", subscriptionId));
    }

    @Override
    @Transactional
    @Caching(evict = {
        @CacheEvict(value = "leads", allEntries = true),
        @CacheEvict(value = "licencas", allEntries = true),
        @CacheEvict(value = "dashboard", allEntries = true)
    })
    public void conferirPagamentoPendente(String subscriptionId) {
        // Com o registro travado, confere de novo: o webhook pode ter resolvido neste meio-tempo
        assinaturaRepository.travarPorSubscriptionId(subscriptionId)
                .filter(assinatura -> assinatura.getStatus() == AssinaturaStatusEnum.PENDING)
                .ifPresent(this::conferirPagamentoInicial);
    }

    private void conferirPagamentoInicial(Assinatura assinatura) {
        var subscriptionId = assinatura.getPagbankSubscriptionId();
        var status = consultarNoPagBank(subscriptionId).getStatus();
        var statusAtual = assinatura.getStatus();
        var aguardandoPagamento = statusAtual == AssinaturaStatusEnum.PENDING || statusAtual == AssinaturaStatusEnum.TRIAL;

        if ("ACTIVE".equalsIgnoreCase(status)) {
            // OVERDUE: uma recusa anterior pode ter sido registrada antes de o pagamento ser confirmado
            if (aguardandoPagamento || statusAtual == AssinaturaStatusEnum.OVERDUE) {
                log.info("Pagamento confirmado no PagBank (status anterior={}), iniciando onboarding: {}", statusAtual, subscriptionId);
                registrarFaturasPagas(assinatura);
                // Nova tentativa de igreja que já usava o sistema: não há o que provisionar, só religar
                var religar = aguardandoPagamento && provisionamentoService.jaProvisionada(assinatura.getLicenca().getIgrejaId());
                onboardingService.processarPagamentoConfirmado(subscriptionId);
                if (religar) publicarReativacao(assinatura.getLicenca());
            } else {
                log.info("Subscription {} já está com status={}, onboarding já foi disparado", subscriptionId, statusAtual);
            }
            return;
        }

        if ("OVERDUE".equalsIgnoreCase(status) && aguardandoPagamento) {
            registrarRecusaInicial(assinatura);
        }
    }

    private void registrarFaturasPagas(Assinatura assinatura) {
        var resposta = pagBankService.listarFaturasAdmin(assinatura.getPagbankSubscriptionId());
        if (resposta == null || resposta.getInvoices() == null) return;
        resposta.getInvoices().stream()
                .filter(f -> "PAID".equalsIgnoreCase(f.getStatus()))
                .forEach(f -> registrarFaturaPaga(assinatura, f));
    }

    private void registrarFaturaPaga(Assinatura assinatura, InvoicesListDto.InvoiceDetail fatura) {
        // Upsert: atualiza se já existe (pode estar PENDING ou DECLINED do checkout)
        var pagamento = pagamentoRepository.findByPagbankInvoiceId(fatura.getId())
            .orElseGet(() -> Pagamento.builder()
                .assinatura(assinatura)
                .pagbankInvoiceId(fatura.getId())
                .formaPagamento(FormaPagamentoEnum.CREDIT_CARD)
                .build());

        // Aviso repetido não reinicia o prazo de arrependimento nem apaga um estorno já registrado
        if (pagamento.getDataPagamento() != null && (pagamento.getStatus() == PagamentoStatusEnum.PAID
                || pagamento.getStatus() == PagamentoStatusEnum.PARTIALLY_REFUNDED
                || pagamento.getStatus() == PagamentoStatusEnum.REFUNDED)) {
            vigenciaLicenca.estenderPeriodoPago(assinatura.getLicenca(), fatura);
            return;
        }

        pagamento.setStatus(PagamentoStatusEnum.PAID);
        pagamento.setValor(valorDaFatura(fatura));
        pagamento.setDataPagamento(OffsetDateTime.now());
        pagamento.setMotivoRecusa(null);
        pagamentoRepository.save(pagamento);

        assinatura.setDataProximaFatura(OffsetDateTime.now().plusYears(1));
        assinaturaRepository.save(assinatura);
        vigenciaLicenca.estenderPeriodoPago(assinatura.getLicenca(), fatura);

        log.info("Invoice paga: {} - Valor: R$ {}", fatura.getId(), pagamento.getValor());
    }

    private void publicarReativacao(Licenca licenca) {
        var reactivationEvent = LicenseReactivationEvent.builder()
                .igrejaId(licenca.getIgrejaId())
                .licencaId(licenca.getId().toString())
                .limiteUsuarios(licenca.getPlano() != null ? licenca.getPlano().getLimiteUsuarios() : null)
                .planoNome(licenca.getPlano() != null ? licenca.getPlano().getNome() : null)
                .build();
        rabbitTemplate.convertAndSend(exchange, sagaLicenseReactivationRoutingKey, reactivationEvent);
        log.info("Reativação publicada após pagamento: igrejaId={}", licenca.getIgrejaId());
    }

    private void registrarRecusaInicial(Assinatura assinatura) {
        var subscriptionId = assinatura.getPagbankSubscriptionId();
        var faturas = pagBankService.listarFaturasAdmin(subscriptionId);
        if (faturas != null && faturas.getInvoices() != null && !faturas.getInvoices().isEmpty()) {
            var fatura = faturas.getInvoices().get(0);
            var pagamento = pagamentoRepository.findByPagbankInvoiceId(fatura.getId())
                .orElseGet(() -> Pagamento.builder()
                    .assinatura(assinatura)
                    .pagbankInvoiceId(fatura.getId())
                    .valor(valorDaFatura(fatura))
                    .formaPagamento(FormaPagamentoEnum.CREDIT_CARD)
                    .build());
            pagamento.setStatus(PagamentoStatusEnum.DECLINED);
            pagamento.setMotivoRecusa(extrairMotivoRecusa(fatura));
            pagamentoRepository.save(pagamento);
        }

        log.info("Pagamento inicial recusado: subscription={}", subscriptionId);
        checkoutRetryService.registrarRecusa(assinatura);
    }

    private void processarSubscriptionCanceled(JsonNode json) {
        var resource = json.has("resource") ? json.path("resource") : json;
        var subscriptionId = resource.path("id").asText();
        assinaturaRepository.findByPagbankSubscriptionId(subscriptionId).ifPresent(assinatura -> {
            if (!confirmaSituacao(subscriptionId, "CANCELED", "EXPIRED")) return;
            if (vigenciaLicenca.cancelarRenovacao(assinatura, "Assinatura cancelada no PagBank", true)) return;

            var licenca = assinatura.getLicenca();

            if (igrejaTemOutraLicenca(licenca)) {
                log.info("Igreja {} tem outra licença em vigor — suspensão não publicada", licenca.getIgrejaId());
                return;
            }

            var suspensionEvent = LicenseSuspensionEvent.builder()
                    .igrejaId(licenca.getIgrejaId())
                    .assinaturaId(assinatura.getId().toString())
                    .motivo("Assinatura cancelada no PagBank")
                    .build();
            rabbitTemplate.convertAndSend(exchange, sagaLicenseSuspensionRoutingKey, suspensionEvent);
            log.info("Suspensão publicada após cancelamento: igrejaId={}", licenca.getIgrejaId());
        });
    }

    private void processarSubscriptionSuspended(JsonNode json) {
        var resource = json.has("resource") ? json.path("resource") : json;
        var subscriptionId = resource.path("id").asText();
        assinaturaRepository.findByPagbankSubscriptionId(subscriptionId).ifPresent(assinatura -> {
            if (!confirmaSituacao(subscriptionId, "SUSPENDED")) return;
            assinatura.setStatus(AssinaturaStatusEnum.SUSPENDED);
            assinaturaRepository.save(assinatura);

            var licenca = assinatura.getLicenca();
            licenca.setStatus(LicencaStatusEnum.SUSPENSA);
            licenca.setDataSuspensao(OffsetDateTime.now());
            licencaRepository.save(licenca);

            if (igrejaTemOutraLicenca(licenca)) {
                log.info("Igreja {} tem outra licença em vigor — suspensão não publicada", licenca.getIgrejaId());
                return;
            }

            var suspensionEvent = LicenseSuspensionEvent.builder()
                    .igrejaId(licenca.getIgrejaId())
                    .assinaturaId(assinatura.getId().toString())
                    .motivo("Assinatura suspensa no PagBank")
                    .build();
            rabbitTemplate.convertAndSend(exchange, sagaLicenseSuspensionRoutingKey, suspensionEvent);
            log.info("Suspensão publicada após suspensão: igrejaId={}", licenca.getIgrejaId());
        });
    }

    private void processarSubscriptionRecurrence(JsonNode json) {
        var resource = json.has("resource") ? json.path("resource") : json;
        var subscriptionId = resource.path("id").asText();

        assinaturaRepository.findByPagbankSubscriptionId(subscriptionId).ifPresent(assinatura -> {
            var noPagBank = consultarNoPagBank(subscriptionId);
            if (assinatura.getStatus() == AssinaturaStatusEnum.OVERDUE && "ACTIVE".equalsIgnoreCase(noPagBank.getStatus())) {
                assinatura.setStatus(AssinaturaStatusEnum.ACTIVE);
            }

            var nextInvoiceAt = noPagBank.getNextInvoiceAt();
            if (nextInvoiceAt != null && !nextInvoiceAt.isEmpty()) {
                try {
                    assinatura.setDataProximaFatura(OffsetDateTime.parse(nextInvoiceAt));
                } catch (Exception e) {
                    log.warn("Erro ao parsear next_invoice_at: {}", nextInvoiceAt);
                }
            }
            assinaturaRepository.save(assinatura);

            try {
                var invoicesDto = pagBankService.listarFaturasAdmin(subscriptionId);
                var invoices = invoicesDto != null ? invoicesDto.getInvoices() : null;
                if (invoices != null && !invoices.isEmpty()) {
                    invoices.stream()
                        .filter(inv -> "PAID".equalsIgnoreCase(inv.getStatus()))
                        .forEach(inv -> registrarFaturaPaga(assinatura, inv));
                }
            } catch (Exception e) {
                log.error("Erro ao buscar invoices da recorrência {}: {}", subscriptionId, e.getMessage());
            }
        });
    }

    private void processarInvoiceCreated(JsonNode json) {
        var resource = json.has("resource") ? json.path("resource") : json;
        var invoiceId = resource.path("id").asText();
        var subscriptionId = resource.path("subscription_id").asText();

        assinaturaRepository.findByPagbankSubscriptionId(subscriptionId).ifPresent(assinatura -> {
            var fatura = consultarFatura(subscriptionId, invoiceId).orElse(null);
            if (fatura != null && pagamentoRepository.findByPagbankInvoiceId(invoiceId).isEmpty()) {
                var pagamento = Pagamento.builder()
                    .assinatura(assinatura)
                    .pagbankInvoiceId(invoiceId)
                    .status(PagamentoStatusEnum.PENDING)
                    .valor(valorDaFatura(fatura))
                    .formaPagamento(FormaPagamentoEnum.CREDIT_CARD)
                    .build();
                pagamentoRepository.save(pagamento);
                log.info("Invoice criada e registrada: {} - subscription: {} - valor: R$ {}",
                    invoiceId, subscriptionId, pagamento.getValor());
            }
        });
    }

    private void processarInvoicePaid(JsonNode json) {
        // Payload vem com envelope {"event":..., "resource":{...}}
        var resource = json.has("resource") ? json.path("resource") : json;
        var invoiceId = resource.path("id").asText();
        var subscriptionId = resource.path("subscription_id").asText();

        var assinatura = assinaturaRepository.findByPagbankSubscriptionId(subscriptionId).orElse(null);
        if (assinatura == null) {
            log.warn("Assinatura não encontrada para invoice paga: {}", invoiceId);
            return;
        }

        var fatura = consultarFatura(subscriptionId, invoiceId)
                .filter(f -> "PAID".equalsIgnoreCase(f.getStatus())).orElse(null);
        if (fatura == null) {
            log.warn("Aviso ignorado: invoice {} não consta como paga no PagBank", invoiceId);
            return;
        }

        registrarFaturaPaga(assinatura, fatura);

        // Reativa usuarios no ws-security se a licença estava suspensa, cancelada ou expirada
        var licenca = assinatura.getLicenca();
        // (só com a assinatura ativa: fatura antiga paga não religa quem cancelou)
        if ((licenca.getStatus() == LicencaStatusEnum.SUSPENSA || licenca.getStatus() == LicencaStatusEnum.CANCELADA
                || licenca.getStatus() == LicencaStatusEnum.EXPIRADA)
                && confirmaSituacao(subscriptionId, "ACTIVE")) {
            licenca.setStatus(LicencaStatusEnum.ATIVA);
            licenca.setDataSuspensao(null);
            licenca.setDataCancelamento(null);
            licenca.setMotivoCancelamento(null);
            licencaRepository.save(licenca);
            igrejaRepository.findById(licenca.getIgrejaId()).ifPresent(igreja -> {
                igreja.setAtivo(true);
                igrejaRepository.save(igreja);
            });

            publicarReativacao(licenca);
        }
    }

    private void processarInvoiceOverdue(JsonNode json) {
        var resource = json.has("resource") ? json.path("resource") : json;
        var subscriptionId = resource.path("id").asText();

        assinaturaRepository.findByPagbankSubscriptionId(subscriptionId).ifPresent(assinatura -> {
            if (!confirmaSituacao(subscriptionId, "OVERDUE")) return;
            var statusAnterior = assinatura.getStatus();
            assinatura.setStatus(AssinaturaStatusEnum.OVERDUE);
            assinaturaRepository.save(assinatura);

            try {
                var invoicesDto = pagBankService.listarFaturasAdmin(subscriptionId);
                var invoices = invoicesDto != null ? invoicesDto.getInvoices() : null;
                if (invoices != null && !invoices.isEmpty()) {
                    invoices.stream()
                        .filter(inv -> "OVERDUE".equals(inv.getStatus()) || "UNPAID".equals(inv.getStatus()))
                        .findFirst()
                        .ifPresent(invoice -> {
                            var valorCentavos = invoice.getAmount() != null && invoice.getAmount().getValue() != null
                                ? invoice.getAmount().getValue() : 0;
                            var pagamento = pagamentoRepository.findByPagbankInvoiceId(invoice.getId())
                                .orElseGet(() -> Pagamento.builder()
                                    .assinatura(assinatura)
                                    .pagbankInvoiceId(invoice.getId())
                                    .valor(MoneyUtil.centavosParaReais(valorCentavos))
                                    .formaPagamento(FormaPagamentoEnum.CREDIT_CARD)
                                    .build());
                            pagamento.setStatus(PagamentoStatusEnum.DECLINED);
                            pagamento.setMotivoRecusa(extrairMotivoRecusa(invoice));
                            pagamentoRepository.save(pagamento);
                            log.warn("Invoice vencida: {} - subscription: {} - motivo: {}",
                                invoice.getId(), subscriptionId, pagamento.getMotivoRecusa());
                        });
                }
            } catch (Exception e) {
                log.error("Erro ao buscar invoices da subscription {}: {}", subscriptionId, e.getMessage());
            }

            // Notifica o lead apenas para falha no pagamento inicial (assinatura ainda PENDING/TRIAL)
            // Renovações anuais com falha são tratadas separadamente (TODO: fluxo de dunning)
            if (statusAnterior == AssinaturaStatusEnum.PENDING || statusAnterior == AssinaturaStatusEnum.TRIAL) {
                checkoutRetryService.registrarRecusa(assinatura);
            }
        });
    }

    /** A documentação não diz como a fatura estornada aparece: só descarta se seguir paga e com a assinatura ativa. */
    private boolean estornoDesmentidoPeloPagBank(Pagamento pagamento) {
        if (pagamento.getAssinatura() == null) return false;
        var subscriptionId = pagamento.getAssinatura().getPagbankSubscriptionId();
        return consultarFatura(subscriptionId, pagamento.getPagbankInvoiceId())
                .filter(f -> "PAID".equalsIgnoreCase(f.getStatus())).isPresent()
                && "ACTIVE".equalsIgnoreCase(consultarNoPagBank(subscriptionId).getStatus());
    }

    private boolean estornoFeitoPeloPainel(Pagamento pagamento) {
        return pagamento.getStatus() == PagamentoStatusEnum.REFUNDED
                || (pagamento.getStatus() == PagamentoStatusEnum.PARTIALLY_REFUNDED && pagamento.getAssinatura() != null
                    && pagamento.getAssinatura().getLicenca().getStatus() == LicencaStatusEnum.CANCELADA);
    }

    private void processarInvoiceRefunded(JsonNode json) {
        var resource = json.has("resource") ? json.path("resource") : json;
        var invoiceId = resource.path("id").asText();

        pagamentoRepository.travarPorInvoiceId(invoiceId).ifPresent(pagamento -> {
            if (estornoFeitoPeloPainel(pagamento)) {
                log.info("Estorno da invoice {} já registrado pelo painel", invoiceId);
                return;
            }
            if (estornoDesmentidoPeloPagBank(pagamento)) {
                log.error("Aviso de estorno não confirmado, conferir no PagBank: invoice={}", invoiceId);
                return;
            }
            pagamento.setStatus(PagamentoStatusEnum.REFUNDED);
            pagamento.setDataEstorno(OffsetDateTime.now());
            pagamento.setValorEstornado(pagamento.getValor());
            pagamentoRepository.save(pagamento);

            var assinatura = pagamento.getAssinatura();
            if (assinatura == null) {
                log.warn("Pagamento {} sem assinatura associada no estorno", pagamento.getId());
                return;
            }

            // Cancela assinatura e licença
            assinatura.setStatus(AssinaturaStatusEnum.CANCELED);
            assinatura.setDataCancelamento(OffsetDateTime.now());
            assinatura.setMotivoCancelamento("Estorno/chargeback solicitado pelo titular do cartão");
            assinaturaRepository.save(assinatura);

            var licenca = assinatura.getLicenca();
            if (licenca != null) {
                licenca.setStatus(LicencaStatusEnum.CANCELADA);
                licenca.setDataCancelamento(OffsetDateTime.now());
                licenca.setMotivoCancelamento("Estorno/chargeback solicitado pelo titular do cartão");
                licencaRepository.save(licenca);

                notificarEstornoEPublicarSuspensao(assinatura, licenca);
            }
        });
        log.info("Invoice estornada (chargeback) processada: {}", invoiceId);
    }

    private void notificarEstornoEPublicarSuspensao(br.eti.logos.entity.landing.Assinatura assinatura,
                                                     br.eti.logos.entity.landing.Licenca licenca) {
        try {
            var lead = leadRepository.findTopByEmailOrderByCriadoEmDesc(assinatura.getEmailCliente()).orElse(null);
            if (lead == null) {
                log.warn("Lead não encontrado para notificação de estorno: {}", assinatura.getEmailCliente());
                return;
            }

            var token = checkoutRetryService.gerarTokenParaAssinatura(assinatura);
            var retryUrl = landingUrl + "/#/retry/" + token;
            var planoNome = licenca.getPlano() != null ? licenca.getPlano().getNome() : "seu plano";
            var lang = "pt"; // TODO: persistir lang no Lead

            emailService.enviarCancelamentoEstorno(
                    assinatura.getEmailCliente(),
                    lead.getNomeResponsavel(),
                    planoNome,
                    retryUrl,
                    lang
            );

            var suspensionEvent = LicenseSuspensionEvent.builder()
                    .igrejaId(licenca.getIgrejaId())
                    .assinaturaId(assinatura.getId().toString())
                    .motivo("Chargeback/estorno")
                    .retryUrl(retryUrl)
                    .build();
            rabbitTemplate.convertAndSend(exchange, sagaLicenseSuspensionRoutingKey, suspensionEvent);

            log.info("Estorno processado: email enviado e suspensão publicada para igrejaId={}", licenca.getIgrejaId());
        } catch (Exception e) {
            log.error("Falha ao processar notificação de estorno para assinatura={}: {}", assinatura.getId(), e.getMessage());
        }
    }

    private String extrairMotivoRecusa(InvoicesListDto.InvoiceDetail invoice) {
        if (invoice.getDeclineReason() != null && !invoice.getDeclineReason().isBlank()) {
            return invoice.getDeclineReason();
        }
        if (invoice.getPaymentResponse() != null) {
            var code = invoice.getPaymentResponse().getCode();
            var message = invoice.getPaymentResponse().getMessage();
            if (code != null || message != null) {
                return String.format("Código: %s - %s",
                    code != null ? code : "N/A",
                    message != null ? message : "Recusado pela operadora");
            }
        }
        return "Pagamento recusado - verifique dados do cartão";
    }

    private WebhookEventTypeEnum detectarTipoEvento(String payload) {
        try {
            var json = objectMapper.readTree(payload);

            if (json.has("event")) {
                var event = json.path("event").asText().toUpperCase().replace(".", "_");
                try {
                    return WebhookEventTypeEnum.valueOf(event);
                } catch (IllegalArgumentException e) {
                    log.warn("Evento desconhecido: {}", event);
                    return WebhookEventTypeEnum.SUBSCRIPTION_UPDATED;
                }
            }

            // Fallback para formato antigo (compatibilidade)
            var status = json.path("resource").path("status").asText().toUpperCase();
            if (status.isEmpty()) {
                status = json.path("status").asText().toUpperCase();
            }

            var hasSubscriptionId = json.has("subscription_id") || json.path("resource").path("id").asText().startsWith("SUBS");

            if (hasSubscriptionId || json.path("resource").has("plan")) {
                return switch (status) {
                    case "ACTIVE" -> WebhookEventTypeEnum.SUBSCRIPTION_ACTIVATED;
                    case "CANCELED" -> WebhookEventTypeEnum.SUBSCRIPTION_CANCELED;
                    case "SUSPENDED" -> WebhookEventTypeEnum.SUBSCRIPTION_SUSPENDED;
                    case "OVERDUE" -> WebhookEventTypeEnum.SUBSCRIPTION_RECURRENCE;
                    default -> WebhookEventTypeEnum.SUBSCRIPTION_CREATED;
                };
            } else {
                return switch (status) {
                    case "PAID" -> WebhookEventTypeEnum.INVOICE_PAID;
                    case "OVERDUE" -> WebhookEventTypeEnum.INVOICE_OVERDUE;
                    case "REFUNDED" -> WebhookEventTypeEnum.INVOICE_REFUNDED;
                    case "CANCELED" -> WebhookEventTypeEnum.INVOICE_CANCELED;
                    default -> WebhookEventTypeEnum.INVOICE_CREATED;
                };
            }
        } catch (Exception e) {
            log.error("Erro ao detectar tipo de evento: {}", e.getMessage());
            return WebhookEventTypeEnum.SUBSCRIPTION_UPDATED;
        }
    }
}
