package br.eti.logos.dto.response;

import java.io.Serializable;
import java.util.List;

/** Sem total: o result_set.total de cupons do PagBank não é confiável. */
public record CupomPaginaDto(List<CupomResponseDto> cupons, int pagina, boolean temMais) implements Serializable {}
