package br.eti.logos.service.onboarding.impl;

import br.eti.logos.core.exception.CupomInvalidoException;
import br.eti.logos.dto.pagbank.InvoicesListDto;
import br.eti.logos.dto.pagbank.PagBankSubscriptionDto;
import br.eti.logos.dto.request.CheckoutRequestDto;
import br.eti.logos.dto.response.CheckoutResultadoDto;
import br.eti.logos.entity.landing.Lead;
import br.eti.logos.entity.landing.Pagamento;
import br.eti.logos.entity.landing.Plano;
import br.eti.logos.enums.CupomErroEnum;
import br.eti.logos.enums.LeadStatusEnum;
import br.eti.logos.enums.PagamentoStatusEnum;
import br.eti.logos.repository.*;
import br.eti.logos.service.cupom.CupomService;
import br.eti.logos.service.onboarding.CheckoutRetryService;
import br.eti.logos.service.onboarding.ProvisionamentoService;
import br.eti.logos.service.pagbank.PagBankService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class OnboardingCupomTest {

    private final LeadRepository leads = mock(LeadRepository.class);
    private final PlanoRepository planos = mock(PlanoRepository.class);
    private final PagamentoRepository pagamentos = mock(PagamentoRepository.class);
    private final PagBankService pagBank = mock(PagBankService.class);
    private final CheckoutRetryService retry = mock(CheckoutRetryService.class);
    private final CupomService cupons = mock(CupomService.class);
    private final OnboardingServiceImpl service = new OnboardingServiceImpl(leads, planos,
            mock(LicencaRepository.class), mock(AssinaturaRepository.class), pagamentos,
            mock(IgrejaRepository.class), pagBank, cupons,
            retry, mock(ProvisionamentoService.class));
    private final UUID planoId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        when(planos.findById(planoId)).thenReturn(Optional.of(Plano.builder().id(planoId).nome("Starter")
                .pagbankPlanId("PLAN_1").valorAnual(new BigDecimal("1997.00")).build()));
        when(pagBank.criarAssinatura(any())).thenReturn(PagBankSubscriptionDto.builder().id("SUBS_1").build());
    }

    @Test
    void enviaOCupomMantendoOValorCheioDoPlano() throws Exception {
        when(cupons.resolverId("PROMO10")).thenReturn("COUP_1");
        service.iniciarCheckout(pedido("PROMO10"));
        var enviado = assinaturaEnviada();
        assertThat(enviado.getCoupon().getId()).isEqualTo("COUP_1");
        assertThat(enviado.getAmount().getValue()).isEqualTo(199700);
    }

    @Test
    void semCupomOCampoNaoVaiNoJson() throws Exception {
        service.iniciarCheckout(pedido(null));
        assertThat(new ObjectMapper().writeValueAsString(assinaturaEnviada())).doesNotContain("coupon");
    }

    @Test
    void cupomInvalidoInterrompeSemEfeitoColateral() {
        when(cupons.resolverId("VELHO")).thenThrow(new CupomInvalidoException(CupomErroEnum.EXPIRADO));
        assertThatThrownBy(() -> service.iniciarCheckout(pedido("VELHO"))).isInstanceOf(CupomInvalidoException.class);
        verifyNoInteractions(leads, pagBank);
    }

    @Test
    void faturaZeradaNaoViraReceitaCheia() {
        when(cupons.resolverId("GRATIS")).thenReturn("COUP_2");
        when(pagBank.listarFaturasAdmin("SUBS_1")).thenReturn(InvoicesListDto.builder().invoices(List.of(
                InvoicesListDto.InvoiceDetail.builder().id("INVO_1").status("PAID")
                        .amount(new InvoicesListDto.Amount(0, "BRL")).build())).build());
        service.iniciarCheckout(pedido("GRATIS"));
        var captor = ArgumentCaptor.forClass(Pagamento.class);
        verify(pagamentos).save(captor.capture());
        assertThat(captor.getValue().getValor()).isEqualByComparingTo("0");
        assertThat(captor.getValue().getStatus()).isEqualTo(PagamentoStatusEnum.PAID);
    }

    @Test
    void cartaoRecusadoDevolveOLinkDaNovaTentativa() {
        when(pagBank.listarFaturasAdmin("SUBS_1")).thenReturn(fatura("OVERDUE"));
        when(retry.registrarRecusa(any())).thenReturn("TOKEN");
        assertThat(service.iniciarCheckout(pedido(null)))
                .isEqualTo(new CheckoutResultadoDto(CheckoutResultadoDto.Status.RECUSADO, "TOKEN"));
    }

    @Test
    void semFaturaAindaOPedidoFicaProcessando() {
        assertThat(service.iniciarCheckout(pedido(null)).status()).isEqualTo(CheckoutResultadoDto.Status.PROCESSANDO);
        verifyNoInteractions(retry);
    }

    @Test
    void segundaIgrejaDoMesmoEmailGanhaContatoProprio() {
        when(leads.findTopByEmailOrderByCriadoEmDesc("joao@example.com")).thenReturn(Optional.of(
                Lead.builder().nomeIgreja("Primeira").status(LeadStatusEnum.CONVERTIDO).build()));
        service.iniciarCheckout(pedido(null));
        verify(leads).saveAndFlush(argThat(l -> "Igreja".equals(l.getNomeIgreja()) && l.getStatus() == LeadStatusEnum.QUALIFICADO));
    }

    private static InvoicesListDto fatura(String status) {
        return InvoicesListDto.builder().invoices(List.of(InvoicesListDto.InvoiceDetail.builder().id("INVO_1")
                .status(status).amount(new InvoicesListDto.Amount(199700, "BRL")).build())).build();
    }

    private PagBankSubscriptionDto assinaturaEnviada() {
        var captor = ArgumentCaptor.forClass(PagBankSubscriptionDto.class);
        verify(pagBank).criarAssinatura(captor.capture());
        return captor.getValue();
    }

    private CheckoutRequestDto pedido(String cupom) {
        return CheckoutRequestDto.builder().planoId(planoId).nomeIgreja("Igreja").cnpj("11444777000161")
                .nomeResponsavel("Joao").email("joao@example.com").telefone("86999990000")
                .cpfResponsavel("11144477735").encryptedCard("x").cardHolderName("JOAO")
                .cardHolderTaxId("11144477735").cardSecurityCode("123").cupom(cupom).build();
    }
}
