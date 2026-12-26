package br.eti.logos.service.cupom.impl;

import br.eti.logos.core.exception.CupomInvalidoException;
import br.eti.logos.dto.pagbank.PagBankCouponDto;
import br.eti.logos.dto.request.CupomRequestDto;
import br.eti.logos.dto.request.CupomValidarRequestDto;
import br.eti.logos.dto.response.CupomAplicadoDto;
import br.eti.logos.entity.landing.Plano;
import br.eti.logos.enums.CupomDuracaoEnum;
import br.eti.logos.enums.CupomErroEnum;
import br.eti.logos.enums.CupomTipoDescontoEnum;
import br.eti.logos.repository.PlanoRepository;
import br.eti.logos.service.cupom.CupomLimiteService;
import br.eti.logos.service.pagbank.PagBankService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class CupomServiceImplTest {

    private final PagBankService pagBank = mock(PagBankService.class);
    private final PlanoRepository planos = mock(PlanoRepository.class);
    private final CupomLimiteService limite = mock(CupomLimiteService.class);
    private final CupomServiceImpl service = new CupomServiceImpl(pagBank, planos, limite);
    private final UUID planoId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        when(planos.findById(planoId)).thenReturn(Optional.of(
                Plano.builder().id(planoId).valorAnual(new BigDecimal("1997.00")).build()));
        when(pagBank.criarCupom(any())).thenAnswer(i -> i.getArgument(0));
        when(pagBank.listarCupons(any(), anyInt(), anyInt())).thenReturn(new PagBankCouponDto.Lista(List.of()));
    }

    /** Valores conferidos com faturas reais do sandbox (percentual truncado, fixo limitado à fatura). */
    @ParameterizedTest
    @CsvSource({
            "PERCENT, 10,     1.99,    1995.01",
            "PERCENT, 5,      0.99,    1996.01",
            "PERCENT, 100,    19.97,   1977.03",
            "PERCENT, 1000,   199.70,  1797.30",
            "PERCENT, 10000,  1997.00, 0.00",
            "AMOUNT,  10000,  100.00,  1897.00",
            "AMOUNT,  300000, 1997.00, 0.00"
    })
    void simulaIgualAoPagBank(String tipo, int valor, BigDecimal desconto, BigDecimal valorFinal) {
        existe(cupom(tipo, valor));
        var r = simular("PROMO10");
        assertThat(r.valorDesconto()).isEqualByComparingTo(desconto);
        assertThat(r.valorFinal()).isEqualByComparingTo(valorFinal);
        assertThat(r.valorOriginal()).isEqualByComparingTo("1997.00");
    }

    @Test
    void codigoIgnoraCaixaEEspacos() {
        existe(cupom("PERCENT", 1000));
        assertThat(simular("  promo10 ").codigo()).isEqualTo("PROMO10");
        assertThat(service.resolverId("Promo10")).isEqualTo("COUP_1");
    }

    @Test
    void semCupomNaoConsultaOPagBank() {
        assertThat(service.resolverId(null)).isNull();
        assertThat(service.resolverId("  ")).isNull();
        verifyNoInteractions(pagBank);
    }

    @Test
    void recusaCupomInexistenteInativoOuExpirado() {
        recusa("PROMO10", CupomErroEnum.NAO_ENCONTRADO);

        var inativo = cupom("PERCENT", 1000);
        inativo.setStatus("INACTIVE");
        existe(inativo);
        recusa("PROMO10", CupomErroEnum.INATIVO);

        var expirado = cupom("PERCENT", 1000);
        expirado.setExpAt(LocalDate.now().minusDays(2).toString());
        existe(expirado);
        recusa("PROMO10", CupomErroEnum.EXPIRADO);
    }

    @Test
    void codigoMalformadoNemChegaAoPagBank() {
        recusa("a b&limit=1", CupomErroEnum.NAO_ENCONTRADO);
        verifyNoInteractions(pagBank);
    }

    @Test
    void criaPercentualEFixoEmCentesimos() {
        service.criar(pedido(CupomTipoDescontoEnum.PERCENTUAL, "12.5").build());
        service.criar(pedido(CupomTipoDescontoEnum.VALOR_FIXO, "150.99")
                .duracao(CupomDuracaoEnum.REPETIR).ciclos(2).limiteUsos(5).validade("2099-12-31").build());

        var captor = ArgumentCaptor.forClass(PagBankCouponDto.class);
        verify(pagBank, times(2)).criarCupom(captor.capture());
        var percentual = captor.getAllValues().get(0);
        assertThat(percentual.getReferenceId()).isEqualTo("PROMO10");
        assertThat(percentual.getDiscount()).isEqualTo(new PagBankCouponDto.Discount("PERCENT", 1250));
        assertThat(percentual.getDuration()).isEqualTo(new PagBankCouponDto.Duration("ONCE", null));
        var fixo = captor.getAllValues().get(1);
        assertThat(fixo.getDiscount()).isEqualTo(new PagBankCouponDto.Discount("AMOUNT", 15099));
        assertThat(fixo.getDuration()).isEqualTo(new PagBankCouponDto.Duration("REPEATING", 2));
        assertThat(fixo.getRedemptionLimit()).isEqualTo(5);
        assertThat(fixo.getExpAt()).isEqualTo("2099-12-31");
    }

    @Test
    void naoCriaCupomInvalidoNemCodigoRepetido() {
        assertThatThrownBy(() -> service.criar(pedido(CupomTipoDescontoEnum.PERCENTUAL, "100.01").build()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.criar(pedido(CupomTipoDescontoEnum.VALOR_FIXO, "10")
                .duracao(CupomDuracaoEnum.REPETIR).build())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.criar(pedido(CupomTipoDescontoEnum.VALOR_FIXO, "10")
                .validade("2020-01-01").build())).isInstanceOf(IllegalArgumentException.class);
        existe(cupom("PERCENT", 1000));
        assertThatThrownBy(() -> service.criar(pedido(CupomTipoDescontoEnum.VALOR_FIXO, "10").build()))
                .isInstanceOf(IllegalStateException.class);
        verify(pagBank, never()).criarCupom(any());
    }

    private CupomAplicadoDto simular(String codigo) {
        return service.simular(new CupomValidarRequestDto(codigo, planoId), "1.1.1.1");
    }

    private void recusa(String codigo, CupomErroEnum erro) {
        assertThatThrownBy(() -> service.resolverId(codigo))
                .isInstanceOfSatisfying(CupomInvalidoException.class, e -> assertThat(e.getErro()).isEqualTo(erro));
    }

    private void existe(PagBankCouponDto cupom) {
        when(pagBank.listarCupons(eq("PROMO10"), anyInt(), anyInt()))
                .thenReturn(new PagBankCouponDto.Lista(List.of(cupom)));
    }

    private static PagBankCouponDto cupom(String tipo, int valor) {
        return PagBankCouponDto.builder().id("COUP_1").referenceId("PROMO10").status("ACTIVE")
                .discount(new PagBankCouponDto.Discount(tipo, valor))
                .duration(new PagBankCouponDto.Duration("ONCE", null)).build();
    }

    private static CupomRequestDto.CupomRequestDtoBuilder pedido(CupomTipoDescontoEnum tipo, String valor) {
        return CupomRequestDto.builder().codigo("promo10").nome("Promo").tipo(tipo)
                .valor(new BigDecimal(valor)).duracao(CupomDuracaoEnum.PRIMEIRA_FATURA);
    }
}
