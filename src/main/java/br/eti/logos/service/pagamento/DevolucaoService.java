package br.eti.logos.service.pagamento;

import br.eti.logos.core.util.DateTimeUtil;
import br.eti.logos.dto.request.CancelarComDevolucaoRequestDto;
import br.eti.logos.dto.request.RefundRequestDto;
import br.eti.logos.dto.response.DevolucaoCancelamentoDto;
import br.eti.logos.entity.landing.Pagamento;
import br.eti.logos.enums.PagamentoStatusEnum;
import br.eti.logos.repository.PagamentoRepository;
import br.eti.logos.service.licenca.AvisoCancelamento;
import br.eti.logos.service.licenca.LicencaService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Cancelamento com dinheiro de volta. Cada passo grava por si: se o estorno falhar, a renovação já está
 * cancelada, a igreja segue com acesso e a operação pode ser repetida.
 */
@Service
@RequiredArgsConstructor
public class DevolucaoService {

    private static final List<PagamentoStatusEnum> COBRADOS = List.of(
            PagamentoStatusEnum.PAID, PagamentoStatusEnum.PARTIALLY_REFUNDED, PagamentoStatusEnum.REFUNDED);

    private final PagamentoRepository pagamentoRepository;
    private final PagamentoService pagamentoService;
    private final LicencaService licencaService;
    private final TransactionTemplate transacao;
    private final AvisoCancelamento avisoCancelamento;

    public DevolucaoCancelamentoDto calcular(UUID licencaId) {
        return transacao.execute(s -> ultimoPagamento(licencaId).map(p -> {
            var calculo = CalculoDevolucao.em(p, CalculoDevolucao.hoje());
            return DevolucaoCancelamentoDto.builder()
                    .pagamentoId(calculo.valor().signum() > 0 ? p.getId() : null)
                    .valor(calculo.valor())
                    .arrependimento(calculo.arrependimento())
                    .automatica(calculo.valor().compareTo(p.getValor()) == 0)
                    .diasRestantes(calculo.diasRestantes())
                    .acessoAte(DateTimeUtil.toIsoString(p.getAssinatura().getLicenca().getDataExpiracao()))
                    .build();
        }).orElseGet(() -> DevolucaoCancelamentoDto.builder().valor(BigDecimal.ZERO).build()));
    }

    public void cancelarComDevolucao(UUID licencaId, CancelarComDevolucaoRequestDto request) {
        var devolucao = calcular(licencaId);
        if (devolucao.getPagamentoId() == null) {
            throw new IllegalStateException("Não há valor a devolver: cancele só a renovação");
        }
        if (devolucao.getValor().compareTo(request.getValor()) != 0) {
            throw new IllegalStateException("O valor a devolver mudou. Abra o cancelamento de novo e confira");
        }
        estornar(licencaId, true, RefundRequestDto.builder()
                .pagamentoId(devolucao.getPagamentoId())
                .valor(request.getValor())
                .motivo(request.getMotivo())
                .devolvidoPorFora(request.isDevolvidoPorFora())
                .build());
    }

    /** Estorno avulso: devolver tudo encerra o acesso; devolver parte é ajuste e não mexe na licença. */
    public void estornar(RefundRequestDto request) {
        record Alvo(UUID licencaId, boolean encerra) { }
        var alvo = transacao.execute(s -> {
            var pagamento = pagamentoRepository.findById(request.getPagamentoId())
                    .orElseThrow(() -> new IllegalArgumentException("Pagamento não encontrado: " + request.getPagamentoId()));
            var saldo = pagamento.getValor().subtract(CalculoDevolucao.estornado(pagamento));
            var licencaId = pagamento.getAssinatura().getLicenca().getId();
            var devolveTudo = request.getValor() == null || request.getValor().compareTo(saldo) >= 0;
            var ehOPeriodoAtual = ultimoPagamento(licencaId).filter(p -> p.getId().equals(pagamento.getId())).isPresent();
            return new Alvo(licencaId, devolveTudo && ehOPeriodoAtual);
        });
        estornar(alvo.licencaId(), alvo.encerra(), request);
    }

    private void estornar(UUID licencaId, boolean encerra, RefundRequestDto request) {
        pagamentoService.validarEstorno(request);
        if (encerra) licencaService.cancelar(licencaId, request.getMotivo(), false);
        pagamentoService.estornar(request);
        if (encerra) licencaService.encerrarAcesso(licencaId, request.getMotivo());

        transacao.executeWithoutResult(s -> pagamentoRepository.findById(request.getPagamentoId()).ifPresent(p ->
                avisoCancelamento.devolucao(p.getAssinatura(),
                        request.getValor() != null ? request.getValor() : p.getValorEstornado(),
                        !request.isDevolvidoPorFora(), encerra)));
    }

    private Optional<Pagamento> ultimoPagamento(UUID licencaId) {
        return pagamentoRepository.findTopByAssinaturaLicencaIdAndStatusInOrderByDataPagamentoDesc(licencaId, COBRADOS);
    }
}
