package br.eti.logos.dto.response;

import br.eti.logos.enums.CupomDuracaoEnum;
import br.eti.logos.enums.CupomTipoDescontoEnum;
import lombok.Builder;

import java.io.Serializable;
import java.math.BigDecimal;

/** Simulação do cupom sobre a anuidade de um plano. */
@Builder
public record CupomAplicadoDto(
        String codigo,
        CupomTipoDescontoEnum tipo,
        BigDecimal valor,
        CupomDuracaoEnum duracao,
        Integer ciclos,
        BigDecimal valorOriginal,
        BigDecimal valorDesconto,
        BigDecimal valorFinal
) implements Serializable {}
