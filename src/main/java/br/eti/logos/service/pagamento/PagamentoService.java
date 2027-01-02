package br.eti.logos.service.pagamento;

import br.eti.logos.dto.request.RefundRequestDto;
import br.eti.logos.dto.response.PagamentoResponseDto;
import br.eti.logos.enums.PagamentoStatusEnum;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.UUID;

public interface PagamentoService {

    Page<PagamentoResponseDto> listar(PagamentoStatusEnum status, Pageable pageable);

    /** Pagamentos recebidos que ainda não têm nota fiscal registrada. */
    Page<PagamentoResponseDto> listarSemNotaFiscal(Pageable pageable);

    Page<PagamentoResponseDto> listarPorIgreja(UUID igrejaId, Pageable pageable);

    PagamentoResponseDto buscarPorId(UUID id);

    /** Recusa antes de qualquer efeito o estorno que não pode ser feito. */
    void validarEstorno(RefundRequestDto request);

    void estornar(RefundRequestDto request);

    void cancelar(UUID pagamentoId, String motivo);

    void retentarCobranca(UUID pagamentoId);
}
