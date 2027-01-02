package br.eti.logos.service.pagamento;

import br.eti.logos.dto.request.CancelarComDevolucaoRequestDto;
import br.eti.logos.dto.request.RefundRequestDto;
import br.eti.logos.entity.landing.Assinatura;
import br.eti.logos.entity.landing.Licenca;
import br.eti.logos.entity.landing.Pagamento;
import br.eti.logos.enums.PagamentoStatusEnum;
import br.eti.logos.repository.*;
import br.eti.logos.service.licenca.AvisoCancelamento;
import br.eti.logos.service.licenca.LicencaService;
import br.eti.logos.service.pagamento.impl.PagamentoServiceImpl;
import br.eti.logos.service.pagbank.PagBankService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** 100% até 7 dias; depois, dias não usados, sem tarifa. Nada é dado como devolvido sem confirmação. */
class DevolucaoServiceTest {

    private static final OffsetDateTime PAGO_EM = OffsetDateTime.parse("2027-01-10T15:00:00-03:00");

    private final PagamentoRepository pagamentos = mock(PagamentoRepository.class);
    private final PagBankService pagBank = mock(PagBankService.class);
    private final LicencaService licencas = mock(LicencaService.class);
    private final AvisoCancelamento aviso = mock(AvisoCancelamento.class);
    private final DevolucaoService service = new DevolucaoService(pagamentos,
            new PagamentoServiceImpl(pagamentos, mock(AssinaturaRepository.class), mock(IgrejaRepository.class),
                    mock(LeadRepository.class), pagBank),
            licencas, new TransactionTemplate(mock(PlatformTransactionManager.class)), aviso);

    private final Licenca licenca = Licenca.builder().id(UUID.randomUUID()).dataExpiracao(PAGO_EM.plusYears(1)).build();
    private final Pagamento pagamento = Pagamento.builder().id(UUID.randomUUID()).pagbankInvoiceId("INVO_1")
            .assinatura(Assinatura.builder().licenca(licenca).build()).valor(new BigDecimal("997.00"))
            .status(PagamentoStatusEnum.PAID).dataPagamento(PAGO_EM).build();

    @BeforeEach
    void setUp() {
        when(pagamentos.findById(pagamento.getId())).thenReturn(Optional.of(pagamento));
        when(pagamentos.travarPorId(pagamento.getId())).thenReturn(Optional.of(pagamento));
        when(pagamentos.findTopByAssinaturaLicencaIdAndStatusInOrderByDataPagamentoDesc(eq(licenca.getId()), any()))
                .thenReturn(Optional.of(pagamento));
    }

    @Test
    void seteDiasDevolvemTudoEOOitavoEProporcional() {
        assertThat(em("2027-01-17").valor()).isEqualByComparingTo("997.00");
        assertThat(em("2027-01-18").arrependimento()).isFalse();
        assertThat(em("2027-01-18").valor()).isEqualByComparingTo("975.15");
    }

    @Test
    void proporcionalAosDiasNaoUsados() {
        assertThat(em("2027-05-10").diasRestantes()).isEqualTo(245);
        assertThat(em("2027-05-10").valor()).isEqualByComparingTo("669.22");
        assertThat(em("2028-01-10").valor()).isZero();
        assertThat(em("2028-03-01").valor()).isZero();
    }

    @Test
    void descontaOQueJaFoiDevolvidoENaoDevolveDuasVezes() {
        pagamento.setStatus(PagamentoStatusEnum.PARTIALLY_REFUNDED);
        pagamento.setValorEstornado(new BigDecimal("669.22"));
        assertThat(em("2027-05-10").valor()).isZero();
        pagamento.setStatus(PagamentoStatusEnum.REFUNDED);
        assertThat(em("2027-01-12").valor()).isZero();
    }

    @Test
    void dentroDoPrazoEstornaNoPagBankEEncerra() {
        pagoHa(3);
        service.cancelarComDevolucao(licenca.getId(), pedido("997.00", false));
        var ordem = inOrder(licencas, pagBank);
        ordem.verify(licencas).cancelar(licenca.getId(), "pedido", false);
        ordem.verify(pagBank).estornarFatura("INVO_1", 99700);
        ordem.verify(licencas).encerrarAcesso(licenca.getId(), "pedido");
        assertThat(pagamento.getStatus()).isEqualTo(PagamentoStatusEnum.REFUNDED);
        verify(aviso).devolucao(pagamento.getAssinatura(), new BigDecimal("997.00"), true, true);
    }

    @Test
    void semConfirmacaoDoPagBankNadaEMarcadoEOAcessoContinua() {
        pagoHa(3);
        doThrow(new IllegalStateException("não confirmou")).when(pagBank).estornarFatura(any(), any());
        assertThatThrownBy(() -> service.cancelarComDevolucao(licenca.getId(), pedido("997.00", false)))
                .isInstanceOf(IllegalStateException.class);
        assertThat(pagamento.getStatus()).isEqualTo(PagamentoStatusEnum.PAID);
        verify(pagamentos, never()).save(any());
        verify(licencas, never()).encerrarAcesso(any(), any());
        verifyNoInteractions(aviso);
    }

    @Test
    void proporcionalSemDevolverPorForaERecusadoSemEfeito() {
        pagoHa(100);
        var valor = service.calcular(licenca.getId()).getValor().toString();
        assertThatThrownBy(() -> service.cancelarComDevolucao(licenca.getId(), pedido(valor, false)))
                .hasMessageContaining("Pix");
        verifyNoInteractions(licencas, pagBank);
    }

    @Test
    void proporcionalDevolvidoPorForaRegistraEEncerraSemChamarOPagBank() {
        pagoHa(100);
        var calculo = service.calcular(licenca.getId());
        assertThat(calculo.isAutomatica()).isFalse();
        service.cancelarComDevolucao(licenca.getId(), pedido(calculo.getValor().toString(), true));
        assertThat(pagamento.getStatus()).isEqualTo(PagamentoStatusEnum.PARTIALLY_REFUNDED);
        assertThat(pagamento.getValorEstornado()).isEqualByComparingTo(calculo.getValor());
        verify(licencas).encerrarAcesso(licenca.getId(), "pedido");
        verify(aviso).devolucao(pagamento.getAssinatura(), calculo.getValor(), false, true);
        verifyNoInteractions(pagBank);
    }

    @Test
    void valorDiferenteDoCalculadoERecusado() {
        pagoHa(100);
        assertThatThrownBy(() -> service.cancelarComDevolucao(licenca.getId(), pedido("997.00", true)))
                .hasMessageContaining("mudou");
        verifyNoInteractions(licencas, pagBank);
    }

    @Test
    void estornoAvulsoParcialNaoMexeNaLicenca() {
        service.estornar(RefundRequestDto.builder().pagamentoId(pagamento.getId()).valor(new BigDecimal("50"))
                .devolvidoPorFora(true).build());
        assertThat(pagamento.getStatus()).isEqualTo(PagamentoStatusEnum.PARTIALLY_REFUNDED);
        verify(aviso).devolucao(pagamento.getAssinatura(), new BigDecimal("50"), false, false);
        verifyNoInteractions(licencas, pagBank);
    }

    private CalculoDevolucao em(String dia) {
        return CalculoDevolucao.em(pagamento, LocalDate.parse(dia));
    }

    private void pagoHa(int dias) {
        pagamento.setDataPagamento(OffsetDateTime.now().minusDays(dias));
        licenca.setDataExpiracao(pagamento.getDataPagamento().plusYears(1));
    }

    private CancelarComDevolucaoRequestDto pedido(String valor, boolean porFora) {
        return new CancelarComDevolucaoRequestDto("pedido", new BigDecimal(valor), porFora);
    }
}
