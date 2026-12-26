package br.eti.logos.service.pagbank.impl;

import br.eti.logos.core.exception.CupomInvalidoException;
import br.eti.logos.dto.pagbank.PagBankSubscriptionDto;
import br.eti.logos.enums.CupomErroEnum;
import br.eti.logos.feign.PagBankOrdersFeign;
import br.eti.logos.feign.PagBankSubscriptionsFeign;
import com.fasterxml.jackson.databind.ObjectMapper;
import feign.FeignException;
import feign.Request;
import feign.RequestTemplate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PagBankServiceImplTest {

    private final PagBankSubscriptionsFeign feign = mock(PagBankSubscriptionsFeign.class);
    private final PagBankServiceImpl service =
            new PagBankServiceImpl(feign, mock(PagBankOrdersFeign.class), new ObjectMapper());

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "pagbankToken", "token");
    }

    @ParameterizedTest
    @CsvSource({"inactivated_coupon, INATIVO", "coupon_above_limit, LIMITE_ATINGIDO", "coupon_xyz, RECUSADO"})
    void traduzRecusaDeCupom(String erro, CupomErroEnum esperado) {
        recusarCom(erro);
        assertThatThrownBy(() -> service.criarAssinatura(assinatura("COUP_1")))
                .isInstanceOfSatisfying(CupomInvalidoException.class,
                        e -> assertThat(e.getErro()).isEqualTo(esperado));
    }

    @Test
    void outrosErrosSeguemOFluxoNormal() {
        recusarCom("invalid_parameter");
        assertThatThrownBy(() -> service.criarAssinatura(assinatura("COUP_1"))).isInstanceOf(FeignException.class);
        assertThatThrownBy(() -> service.criarAssinatura(assinatura(null))).isInstanceOf(FeignException.class);
    }

    private void recusarCom(String erro) {
        var corpo = "{\"error_messages\":[{\"error\":\"" + erro + "\"}]}";
        var request = Request.create(Request.HttpMethod.POST, "/subscriptions", Map.of(), null, new RequestTemplate());
        when(feign.criarAssinatura(any(), any())).thenThrow(new FeignException.UnprocessableEntity(
                "422", request, corpo.getBytes(StandardCharsets.UTF_8), Map.of()));
    }

    private static PagBankSubscriptionDto assinatura(String cupomId) {
        return PagBankSubscriptionDto.builder()
                .plan(new PagBankSubscriptionDto.PagBankPlanRef("PLAN_1"))
                .coupon(PagBankSubscriptionDto.PagBankCouponRef.de(cupomId))
                .build();
    }
}
