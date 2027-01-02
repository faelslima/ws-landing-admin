package br.eti.logos.service.pagbank.impl;

import br.eti.logos.core.exception.CupomInvalidoException;
import br.eti.logos.dto.pagbank.*;
import br.eti.logos.enums.CupomErroEnum;
import br.eti.logos.feign.PagBankOrdersFeign;
import br.eti.logos.feign.PagBankSubscriptionsFeign;
import br.eti.logos.service.pagbank.PagBankService;
import com.fasterxml.jackson.databind.ObjectMapper;
import feign.FeignException;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class PagBankServiceImpl implements PagBankService {

    private final PagBankSubscriptionsFeign subscriptionsFeign;
    private final PagBankOrdersFeign ordersFeign;
    private final ObjectMapper objectMapper;

    @Value("${pagbank.token}")
    private String pagbankToken;

    @Value("${pagbank.subscriptions.url}")
    private String subscriptionsUrl;

    @Value("${pagbank.orders.url}")
    private String ordersUrl;

    @PostConstruct
    public void logConfig() {
        if (pagbankToken == null || pagbankToken.isBlank()) {
            log.error("[PagBank] PAGBANK_TOKEN nao configurado! Todas as chamadas a API falharao com 401.");
        } else {
            log.info("[PagBank] Configuracao validada — token: {} chars, subscriptions: {}, orders: {}",
                    pagbankToken.trim().length(), subscriptionsUrl, ordersUrl);
        }
    }

    private String bearerToken() {
        return "Bearer " + pagbankToken.trim();
    }

    // ========================================================================
    // PLANS
    // ========================================================================

    @Override
    public PagBankPlanDto criarPlano(PagBankPlanDto planDto) {
        log.info("Criando plano no PagBank: {}", planDto.getName());
        var response = subscriptionsFeign.criarPlano(bearerToken(), planDto);
        return response.getBody();
    }

    @Override
    public PagBankPlanDto consultarPlano(String planId) {
        var response = subscriptionsFeign.consultarPlano(bearerToken(), planId);
        return response.getBody();
    }

    @Override
    public PagBankSubscriptionDto criarAssinatura(PagBankSubscriptionDto subscriptionDto) {
        log.info("Criando assinatura no PagBank para plano: {}", subscriptionDto.getPlan().getId());
        try {
            return subscriptionsFeign.criarAssinatura(bearerToken(), subscriptionDto).getBody();
        } catch (FeignException e) {
            var erroCupom = subscriptionDto.getCoupon() == null ? null : identificarErroCupom(e);
            if (erroCupom != null) {
                log.info("PagBank recusou o cupom {}: {}", subscriptionDto.getCoupon().getId(), erroCupom);
                throw new CupomInvalidoException(erroCupom);
            }
            throw e;
        }
    }

    /** @return null se a recusa do PagBank não for sobre o cupom */
    private CupomErroEnum identificarErroCupom(FeignException e) {
        String codigo;
        try {
            codigo = objectMapper.readTree(e.contentUTF8()).path("error_messages").path(0).path("error").asText();
        } catch (Exception ex) {
            return null;
        }
        if (!codigo.contains("coupon")) return null;
        if (codigo.contains("inactivated")) return CupomErroEnum.INATIVO;
        if (codigo.contains("above_limit")) return CupomErroEnum.LIMITE_ATINGIDO;
        if (codigo.contains("expired")) return CupomErroEnum.EXPIRADO;
        if (codigo.contains("not_found")) return CupomErroEnum.NAO_ENCONTRADO;
        return CupomErroEnum.RECUSADO;
    }

    @Override
    public PagBankCouponDto criarCupom(PagBankCouponDto coupon) {
        return subscriptionsFeign.criarCupom(bearerToken(), coupon);
    }

    @Override
    public PagBankCouponDto.Lista listarCupons(String referenceId, int pagina, int limite) {
        return subscriptionsFeign.listarCupons(bearerToken(), referenceId, pagina, limite);
    }

    @Override
    public void ativarCupom(String couponId) {
        log.info("Ativando cupom no PagBank: {}", couponId);
        subscriptionsFeign.ativarCupom(bearerToken(), couponId);
    }

    @Override
    public void inativarCupom(String couponId) {
        log.info("Inativando cupom no PagBank: {}", couponId);
        subscriptionsFeign.inativarCupom(bearerToken(), couponId);
    }

    @Override
    public PagBankSubscriptionDto consultarAssinatura(String subscriptionId) {
        var response = subscriptionsFeign.consultarAssinatura(bearerToken(), subscriptionId);
        return response.getBody();
    }

    @Override
    public void cancelarAssinatura(String subscriptionId) {
        log.info("Cancelando assinatura no PagBank: {}", subscriptionId);
        subscriptionsFeign.cancelarAssinatura(bearerToken(), subscriptionId);
    }

    @Override
    public void suspenderAssinatura(String subscriptionId) {
        log.info("Suspendendo assinatura no PagBank: {}", subscriptionId);
        subscriptionsFeign.suspenderAssinatura(bearerToken(), subscriptionId);
    }

    @Override
    public void reativarAssinatura(String subscriptionId) {
        log.info("Reativando assinatura no PagBank: {}", subscriptionId);
        subscriptionsFeign.reativarAssinatura(bearerToken(), subscriptionId);
    }

    @Override
    public InvoicesListDto listarFaturasAdmin(String subscriptionId) {
        log.debug("Listando faturas da assinatura {} no PagBank", subscriptionId);
        return subscriptionsFeign.listarFaturasAdmin(bearerToken(), subscriptionId);
    }

    @Override
    public void retentarFatura(String subscriptionId) {
        log.info("Retentando fatura no PagBank: subscriptionId={}", subscriptionId);
        subscriptionsFeign.retentarFatura(bearerToken(), subscriptionId);
    }

    // ========================================================================
    // SUBSCRIPTIONS (novos métodos para AdminPagSeguroApi)
    // ========================================================================

    @Override
    public SubscriptionsListDto listarAssinaturas(
            String searchQuery,
            String status,
            String paymentMethodType,
            String createdAtStart,
            String createdAtEnd,
            String planId,
            String customerId,
            String referenceId,
            Integer offset,
            Integer limit) {
        log.debug("Listando assinaturas no PagBank - status: {}, payment_method: {}, search: {}, offset: {}, limit: {}",
                status, paymentMethodType, searchQuery, offset, limit);
        return subscriptionsFeign.listarAssinaturas(
                bearerToken(),
                searchQuery,
                status,
                paymentMethodType,
                createdAtStart,
                createdAtEnd,
                planId,
                customerId,
                referenceId,
                offset,
                limit
        );
    }

    @Override
    public PagBankSubscriptionResponseDto buscarAssinaturaPorId(String subscriptionId) {
        log.debug("Buscando assinatura {} no PagBank", subscriptionId);
        return subscriptionsFeign.buscarAssinaturaPorId(bearerToken(), subscriptionId);
    }

    @Override
    public PagBankSubscriptionResponseDto suspenderAssinaturaAdmin(String subscriptionId) {
        log.info("Suspendendo assinatura {} no PagBank", subscriptionId);
        return subscriptionsFeign.suspenderAssinaturaAdmin(bearerToken(), subscriptionId);
    }

    @Override
    public PagBankSubscriptionResponseDto reativarAssinaturaAdmin(String subscriptionId) {
        log.info("Reativando assinatura {} no PagBank", subscriptionId);
        return subscriptionsFeign.reativarAssinaturaAdmin(bearerToken(), subscriptionId);
    }

    @Override
    public PagBankSubscriptionResponseDto cancelarAssinaturaAdmin(String subscriptionId) {
        log.warn("Cancelando assinatura {} no PagBank (IRREVERSÍVEL)", subscriptionId);
        return subscriptionsFeign.cancelarAssinaturaAdmin(bearerToken(), subscriptionId);
    }

    // ========================================================================
    // CUSTOMERS
    // ========================================================================

    @Override
    public br.eti.logos.dto.pagbank.CustomersListDto listarClientes(String searchQuery, Integer offset, Integer limit) {
        log.debug("Listando clientes no PagBank - q: {}, offset: {}, limit: {}", searchQuery, offset, limit);
        return subscriptionsFeign.listarClientes(bearerToken(), searchQuery, offset, limit);
    }

    @Override
    public br.eti.logos.dto.pagbank.CustomersListDto.Customer buscarCliente(String customerId) {
        log.debug("Buscando cliente {} no PagBank", customerId);
        return subscriptionsFeign.buscarCliente(bearerToken(), customerId);
    }

    @Override
    public br.eti.logos.dto.pagbank.CustomersListDto.Customer atualizarCliente(
            String customerId,
            br.eti.logos.dto.pagbank.UpdateCustomerRequestDto request) {
        log.info("Atualizando dados cadastrais do cliente {} no PagBank", customerId);
        return subscriptionsFeign.atualizarCliente(bearerToken(), customerId, request);
    }

    @Override
    public void atualizarBillingInfo(
            String customerId,
            java.util.List<br.eti.logos.dto.pagbank.UpdateBillingInfoRequestDto> billingInfo) {
        log.info("Atualizando billing_info do cliente {} no PagBank", customerId);
        subscriptionsFeign.atualizarBillingInfo(bearerToken(), customerId, billingInfo);
    }

    // ========================================================================
    // ORDERS
    // ========================================================================

    @Override
    public void estornarFatura(String invoiceId, Integer valorCentavos) {
        try {
            var resposta = subscriptionsFeign.listarPagamentosDaFatura(bearerToken(), invoiceId);
            var pagamentos = resposta != null && resposta.getPayments() != null
                    ? resposta.getPayments() : java.util.List.<br.eti.logos.dto.pagbank.InvoicePaymentsDto.Payment>of();

            var aprovado = pagamentos.stream().filter(p -> "APPROVED".equalsIgnoreCase(p.getStatus())).findFirst();
            if (aprovado.isEmpty()) {
                if (pagamentos.stream().anyMatch(p -> "REFUNDED".equalsIgnoreCase(p.getStatus()))) {
                    log.info("Fatura {} já estava estornada no PagBank", invoiceId);
                    return;
                }
                throw new IllegalStateException("O PagBank não tem pagamento aprovado para esta fatura");
            }

            var paymentId = aprovado.get().getId();
            var estorno = subscriptionsFeign.estornarPagamento(bearerToken(), paymentId.replaceAll("[^A-Za-z0-9]", ""),
                    paymentId, br.eti.logos.dto.pagbank.RefundRequestPagBankDto.de(valorCentavos));
            if (estorno == null || !"SUCCESS".equalsIgnoreCase(estorno.getStatus())) {
                throw new IllegalStateException("O PagBank não confirmou o estorno. Confira no PagBank antes de tentar de novo");
            }
            log.info("Fatura {} estornada no PagBank: {}", invoiceId, estorno.getId());
        } catch (FeignException e) {
            log.error("Estorno da fatura {} não confirmado pelo PagBank: {}", invoiceId, e.getMessage());
            throw new IllegalStateException("O PagBank não confirmou o estorno. Confira no PagBank antes de tentar de novo", e);
        }
    }

    // ========================================================================
    // WEBHOOKS
    // ========================================================================

    @Override
    public PagBankNotificationPreferencesDto consultarPreferenciasNotificacao() {
        log.info("Consultando preferências de notificação no PagBank");
        var response = subscriptionsFeign.consultarPreferenciasNotificacao(bearerToken());
        return response.getBody();
    }

    @Override
    public void atualizarPreferenciasNotificacao(PagBankNotificationPreferencesDto preferences) {
        log.info("Atualizando preferências de notificação no PagBank: {} URLs", preferences.getUrls() != null ? preferences.getUrls().size() : 0);
        subscriptionsFeign.atualizarPreferenciasNotificacao(bearerToken(), preferences);
    }
}
