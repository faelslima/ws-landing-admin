package br.eti.logos.service.cupom;

import br.eti.logos.dto.request.CupomRequestDto;
import br.eti.logos.dto.request.CupomValidarRequestDto;
import br.eti.logos.dto.response.CupomAplicadoDto;
import br.eti.logos.dto.response.CupomPaginaDto;
import br.eti.logos.dto.response.CupomResponseDto;

public interface CupomService {

    /** @param codigo filtro exato opcional */
    CupomPaginaDto listar(String codigo, int pagina, int limite);

    CupomResponseDto criar(CupomRequestDto request);

    void ativar(String cupomId);

    void inativar(String cupomId);

    /** Valida o cupom e calcula o desconto sobre o plano, sem consumir uso. */
    CupomAplicadoDto simular(CupomValidarRequestDto request, String ip);

    /**
     * Resolve o código digitado para o ID do cupom no PagBank.
     *
     * @return null quando nenhum código foi informado
     * @throws br.eti.logos.core.exception.CupomInvalidoException se o cupom não puder ser usado
     */
    String resolverId(String codigo);
}
