package br.eti.logos.service.pagbank.impl;

import br.eti.logos.dto.pagbank.InvoicesListDto;
import br.eti.logos.dto.pagbank.PagBankSubscriptionResponseDto;
import br.eti.logos.dto.saga.LicenseReactivationEvent;
import br.eti.logos.dto.saga.LicenseSuspensionEvent;
import br.eti.logos.entity.landing.Assinatura;
import br.eti.logos.entity.landing.Licenca;
import br.eti.logos.entity.landing.Pagamento;
import br.eti.logos.enums.AssinaturaStatusEnum;
import br.eti.logos.enums.LicencaStatusEnum;
import br.eti.logos.enums.PagamentoStatusEnum;
import br.eti.logos.repository.*;
import br.eti.logos.service.email.EmailService;
import br.eti.logos.service.licenca.AvisoCancelamento;
import br.eti.logos.service.licenca.VigenciaLicenca;
import br.eti.logos.service.onboarding.CheckoutRetryService;
import br.eti.logos.service.onboarding.OnboardingService;
import br.eti.logos.service.onboarding.ProvisionamentoService;
import br.eti.logos.service.pagbank.PagBankService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** O aviso do PagBank não tem prova de origem: só vale o que a API do PagBank confirmar. */
class WebhookProcessorServiceImplTest {

    private final AssinaturaRepository assinaturas = mock(AssinaturaRepository.class);
    private final LicencaRepository licencas = mock(LicencaRepository.class);
    private final PagamentoRepository pagamentos = mock(PagamentoRepository.class);
    private final ProvisionamentoService provisionamento = mock(ProvisionamentoService.class);
    private final OnboardingService onboarding = mock(OnboardingService.class);
    private final CheckoutRetryService retry = mock(CheckoutRetryService.class);
    private final RabbitTemplate rabbit = mock(RabbitTemplate.class);
    private final PagBankService pagBank = mock(PagBankService.class);
    private final AvisoCancelamento aviso = mock(AvisoCancelamento.class);
    private final WebhookProcessorServiceImpl service = new WebhookProcessorServiceImpl(
            mock(WebhookEventRepository.class), assinaturas, licencas, pagamentos, mock(LeadRepository.class),
            onboarding, retry, provisionamento, mock(EmailService.class), rabbit, new ObjectMapper(), pagBank,
            new VigenciaLicenca(assinaturas, licencas, pagamentos, aviso), mock(IgrejaRepository.class));

    private final Licenca licenca = Licenca.builder().id(UUID.randomUUID()).igrejaId("IGREJA").status(LicencaStatusEnum.ATIVA).build();
    private final Assinatura assinatura = Assinatura.builder().id(UUID.randomUUID()).licenca(licenca)
            .pagbankSubscriptionId("SUBS_1").emailCliente("a@example.com").status(AssinaturaStatusEnum.PENDING).build();

    @BeforeEach
    void setUp() {
        when(assinaturas.findByPagbankSubscriptionId("SUBS_1")).thenReturn(Optional.of(assinatura));
        when(assinaturas.travarPorSubscriptionId("SUBS_1")).thenReturn(Optional.of(assinatura));
    }

    @Test
    void ativacaoForjadaNaoLiberaOSistema() {
        noPagBank("OVERDUE");
        aviso("subscription.activated", "ACTIVE");
        verifyNoInteractions(onboarding);
    }

    @Test
    void ativacaoConfirmadaLibera() {
        noPagBank("ACTIVE");
        aviso("subscription.activated", "ACTIVE");
        verify(onboarding).processarPagamentoConfirmado("SUBS_1");
    }

    @Test
    void semRespostaDoPagBankOAvisoVoltaParaAFila() {
        when(pagBank.buscarAssinaturaPorId("SUBS_1")).thenThrow(new IllegalStateException("fora do ar"));
        assertThatThrownBy(() -> aviso("subscription.activated", "ACTIVE")).isInstanceOf(RuntimeException.class);
        verifyNoInteractions(onboarding);
    }

    @Test
    void assinaturaDesconhecidaNemConsultaOPagBank() {
        service.processarEventoAsync("{\"event\":\"subscription.activated\",\"resource\":{\"id\":\"SUBS_X\",\"status\":\"ACTIVE\"}}");
        verifyNoInteractions(pagBank, onboarding);
    }

    @Test
    void recusaDepoisDoCheckoutAvisaOClienteUmaVez() {
        noPagBank("OVERDUE");
        aviso("subscription.initial", "OVERDUE");
        verify(retry).registrarRecusa(assinatura);
        assinatura.setStatus(AssinaturaStatusEnum.OVERDUE);
        aviso("subscription.initial", "OVERDUE");
        verify(retry, times(1)).registrarRecusa(any());
    }

    @Test
    void cancelamentoForjadoNaoBloqueia() {
        noPagBank("ACTIVE");
        aviso("subscription.canceled", "CANCELED");
        assertThat(licenca.getStatus()).isEqualTo(LicencaStatusEnum.ATIVA);
        verifyNoInteractions(rabbit);
    }

    @Test
    void cancelamentoSemPeriodoPagoBloqueia() {
        licenca.setDataExpiracao(OffsetDateTime.now().minusDays(1));
        noPagBank("CANCELED");
        aviso("subscription.canceled", "CANCELED");
        assertThat(licenca.getStatus()).isEqualTo(LicencaStatusEnum.CANCELADA);
        verify(rabbit).convertAndSend(any(), any(), any(LicenseSuspensionEvent.class));
    }

    @Test
    void cancelamentoComPeriodoPagoMantemOAcesso() {
        assinatura.setStatus(AssinaturaStatusEnum.ACTIVE);
        licenca.setDataExpiracao(OffsetDateTime.now().plusMonths(6));
        noPagBank("CANCELED");
        aviso("subscription.canceled", "CANCELED");
        aviso("subscription.canceled", "CANCELED");
        assertThat(assinatura.getStatus()).isEqualTo(AssinaturaStatusEnum.CANCELED);
        assertThat(licenca.getStatus()).isEqualTo(LicencaStatusEnum.ATIVA);
        assertThat(licenca.getDataCancelamento()).isNotNull();
        verify(aviso, times(1)).renovacaoCancelada(assinatura, licenca.getDataExpiracao());
        verifyNoInteractions(rabbit);
    }

    @Test
    void cancelamentoDepoisDeEstornoBloqueiaNaHora() {
        assinatura.setStatus(AssinaturaStatusEnum.ACTIVE);
        licenca.setDataExpiracao(OffsetDateTime.now().plusMonths(6));
        when(pagamentos.findTopByAssinaturaIdAndStatusInOrderByDataPagamentoDesc(any(), any()))
                .thenReturn(Optional.of(Pagamento.builder().status(PagamentoStatusEnum.REFUNDED).build()));
        noPagBank("CANCELED");
        aviso("subscription.canceled", "CANCELED");
        assertThat(licenca.getStatus()).isEqualTo(LicencaStatusEnum.CANCELADA);
        verify(rabbit).convertAndSend(any(), any(), any(LicenseSuspensionEvent.class));
    }

    @Test
    void renovacaoPagaEstendeUmAnoUmaVezSo() {
        var emissao = OffsetDateTime.now().minusHours(2);
        licenca.setDataExpiracao(emissao);
        fatura("PAID", emissao.toString());
        faturaPaga();
        faturaPaga();
        assertThat(licenca.getDataExpiracao()).isEqualTo(emissao.plusYears(1));
    }

    @Test
    void renovacaoPagaComAtrasoReligaQuemExpirou() {
        licenca.setStatus(LicencaStatusEnum.EXPIRADA);
        fatura("PAID");
        noPagBank("ACTIVE");
        faturaPaga();
        assertThat(licenca.getStatus()).isEqualTo(LicencaStatusEnum.ATIVA);
        verify(rabbit).convertAndSend(any(), any(), any(LicenseReactivationEvent.class));
    }

    @Test
    void cancelamentoDaAssinaturaSubstituidaNaoBloqueiaAIgrejaPaga() {
        noPagBank("CANCELED");
        when(licencas.existsByIgrejaIdAndIdNotAndStatusIn(eq("IGREJA"), eq(licenca.getId()), any())).thenReturn(true);
        aviso("subscription.canceled", "CANCELED");
        assertThat(assinatura.getStatus()).isEqualTo(AssinaturaStatusEnum.CANCELED);
        verifyNoInteractions(rabbit);
    }

    @Test
    void faturaPagaForjadaNaoReativaNemRegistraReceita() {
        licenca.setStatus(LicencaStatusEnum.SUSPENSA);
        fatura("OVERDUE");
        faturaPaga();
        verify(pagamentos, never()).save(any());
        verifyNoInteractions(rabbit);
    }

    @Test
    void faturaAntigaPagaNaoReligaQuemCancelou() {
        licenca.setStatus(LicencaStatusEnum.CANCELADA);
        fatura("PAID");
        noPagBank("CANCELED");
        faturaPaga();
        verifyNoInteractions(rabbit);
    }

    @Test
    void faturaPagaConfirmadaReativaComOValorDoPagBank() {
        licenca.setStatus(LicencaStatusEnum.SUSPENSA);
        fatura("PAID");
        noPagBank("ACTIVE");
        faturaPaga();
        verify(pagamentos).save(argThat(p -> p.getValor().compareTo(new java.math.BigDecimal("1227")) == 0));
        verify(rabbit).convertAndSend(any(), any(), any(LicenseReactivationEvent.class));
    }

    @Test
    void estornoDesmentidoNaoCancela() {
        pagamentoGravado();
        fatura("PAID");
        noPagBank("ACTIVE");
        estorno();
        assertThat(licenca.getStatus()).isEqualTo(LicencaStatusEnum.ATIVA);
    }

    @Test
    void estornoComAssinaturaEncerradaCancela() {
        var pagamento = pagamentoGravado();
        fatura("PAID");
        noPagBank("CANCELED");
        estorno();
        assertThat(pagamento.getStatus()).isEqualTo(PagamentoStatusEnum.REFUNDED);
        assertThat(licenca.getStatus()).isEqualTo(LicencaStatusEnum.CANCELADA);
    }

    @Test
    void avisoDoEstornoFeitoNoPainelNaoEnviaCobrancaNemCancelaDeNovo() {
        pagamentoGravado().setStatus(PagamentoStatusEnum.REFUNDED);
        estorno();
        verify(pagamentos, never()).save(any());
        verifyNoInteractions(rabbit, pagBank);
    }

    @Test
    void avisoRepetidoNaoReiniciaOPrazoNemApagaEstorno() {
        var pago = OffsetDateTime.now().minusDays(30);
        var pagamento = pagamentoGravado();
        pagamento.setDataPagamento(pago);
        pagamento.setStatus(PagamentoStatusEnum.PARTIALLY_REFUNDED);
        fatura("PAID");
        faturaPaga();
        assertThat(pagamento.getDataPagamento()).isEqualTo(pago);
        assertThat(pagamento.getStatus()).isEqualTo(PagamentoStatusEnum.PARTIALLY_REFUNDED);
    }

    @Test
    void conferenciaLiberaPendenteQuePagouERegistraAReceita() {
        noPagBank("ACTIVE");
        fatura("PAID");
        service.conferirPagamentoPendente("SUBS_1");
        verify(onboarding).processarPagamentoConfirmado("SUBS_1");
        verify(pagamentos).save(argThat(p -> p.getStatus() == PagamentoStatusEnum.PAID));
        verifyNoInteractions(rabbit);
    }

    @Test
    void conferenciaReligaIgrejaQueJaUsavaOSistema() {
        noPagBank("ACTIVE");
        when(provisionamento.jaProvisionada("IGREJA")).thenReturn(true);
        service.conferirPagamentoPendente("SUBS_1");
        verify(rabbit).convertAndSend(any(), any(), any(LicenseReactivationEvent.class));
    }

    @Test
    void conferenciaNaoRepeteOQueOWebhookJaResolveu() {
        assinatura.setStatus(AssinaturaStatusEnum.ACTIVE);
        service.conferirPagamentoPendente("SUBS_1");
        verifyNoInteractions(pagBank, onboarding);
    }

    @Test
    void conferenciaEsperaEnquantoOPagBankNaoResponde() {
        noPagBank("PENDING");
        service.conferirPagamentoPendente("SUBS_1");
        verifyNoInteractions(onboarding, retry, rabbit);
    }

    @Test
    void conferenciaAvisaRecusa() {
        noPagBank("OVERDUE");
        service.conferirPagamentoPendente("SUBS_1");
        verify(retry).registrarRecusa(assinatura);
    }

    private Pagamento pagamentoGravado() {
        var pagamento = Pagamento.builder().id(UUID.randomUUID()).assinatura(assinatura).pagbankInvoiceId("INVO_1")
                .status(PagamentoStatusEnum.PAID).build();
        when(pagamentos.findByPagbankInvoiceId("INVO_1")).thenReturn(Optional.of(pagamento));
        when(pagamentos.travarPorInvoiceId("INVO_1")).thenReturn(Optional.of(pagamento));
        return pagamento;
    }

    private void noPagBank(String status) {
        when(pagBank.buscarAssinaturaPorId("SUBS_1"))
                .thenReturn(PagBankSubscriptionResponseDto.builder().id("SUBS_1").status(status).build());
    }

    private void fatura(String status) {
        fatura(status, null);
    }

    private void fatura(String status, String emissao) {
        when(pagBank.listarFaturasAdmin("SUBS_1")).thenReturn(InvoicesListDto.builder().invoices(List.of(
                InvoicesListDto.InvoiceDetail.builder().id("INVO_1").status(status).createdAt(emissao)
                        .amount(new InvoicesListDto.Amount(122700, "BRL")).build())).build());
    }

    private void aviso(String evento, String status) {
        service.processarEventoAsync("{\"event\":\"%s\",\"resource\":{\"id\":\"SUBS_1\",\"status\":\"%s\"}}".formatted(evento, status));
    }

    private void faturaPaga() {
        service.processarEventoAsync("{\"event\":\"invoice.paid\",\"resource\":{\"id\":\"INVO_1\",\"subscription_id\":\"SUBS_1\",\"amount\":{\"value\":1}}}");
    }

    private void estorno() {
        service.processarEventoAsync("{\"event\":\"refund.created\",\"resource\":{\"id\":\"INVO_1\"}}");
    }
}
