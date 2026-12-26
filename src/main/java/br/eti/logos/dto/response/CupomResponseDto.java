package br.eti.logos.dto.response;

import br.eti.logos.enums.CupomDuracaoEnum;
import br.eti.logos.enums.CupomTipoDescontoEnum;
import lombok.Builder;

import java.io.Serializable;
import java.math.BigDecimal;

@Builder
public record CupomResponseDto(
        String id,
        String codigo,
        String nome,
        CupomTipoDescontoEnum tipo,
        BigDecimal valor,
        CupomDuracaoEnum duracao,
        Integer ciclos,
        Integer limiteUsos,
        String validade,
        boolean ativo,
        boolean emUso,
        String criadoEm
) implements Serializable {}
