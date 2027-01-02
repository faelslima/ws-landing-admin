package br.eti.logos.service.licenca;

import br.eti.logos.dto.pagbank.InvoicesListDto;
import br.eti.logos.entity.landing.Assinatura;
import br.eti.logos.entity.landing.Licenca;
import br.eti.logos.enums.AssinaturaStatusEnum;
import br.eti.logos.enums.LicencaStatusEnum;
import br.eti.logos.enums.PagamentoStatusEnum;
import br.eti.logos.repository.AssinaturaRepository;
import br.eti.logos.repository.LicencaRepository;
import br.eti.logos.repository.PagamentoRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;

/**
 * Até quando a igreja pode usar o sistema. Cancelar encerra só a renovação: o acesso segue até
 * {@code dataExpiracao}, quando a verificação diária bloqueia.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class VigenciaLicenca {

    private static final List<PagamentoStatusEnum> COBRADOS = List.of(
            PagamentoStatusEnum.PAID, PagamentoStatusEnum.PARTIALLY_REFUNDED, PagamentoStatusEnum.REFUNDED);

    private final AssinaturaRepository assinaturaRepository;
    private final LicencaRepository licencaRepository;
    private final PagamentoRepository pagamentoRepository;
    private final AvisoCancelamento avisoCancelamento;

    /**
     * @param avisarCliente {@code false} quando outra operação dará o desfecho (devolução ou bloqueio)
     * @return {@code true} se a igreja mantém o acesso; {@code false} se quem chamou deve bloqueá-la
     */
    public boolean cancelarRenovacao(Assinatura assinatura, String motivo, boolean avisarCliente) {
        var licenca = assinatura.getLicenca();
        var mantemAcesso = periodoPagoEmVigor(assinatura, licenca);

        if (assinatura.getStatus() != AssinaturaStatusEnum.CANCELED) {
            assinatura.setStatus(AssinaturaStatusEnum.CANCELED);
            assinatura.setDataCancelamento(OffsetDateTime.now());
            assinatura.setMotivoCancelamento(motivo);
            assinaturaRepository.save(assinatura);
        }

        if (!mantemAcesso) licenca.setStatus(LicencaStatusEnum.CANCELADA);
        if (licenca.getDataCancelamento() == null) {
            // Só na primeira vez: o aviso do PagBank chega depois do cancelamento feito no painel
            if (mantemAcesso && avisarCliente) avisoCancelamento.renovacaoCancelada(assinatura, licenca.getDataExpiracao());
            licenca.setDataCancelamento(OffsetDateTime.now());
            licenca.setMotivoCancelamento(motivo);
        }
        licencaRepository.save(licenca);

        log.info("Renovação cancelada: licenca={} acesso={}", licenca.getId(),
                mantemAcesso ? "até " + licenca.getDataExpiracao() : "encerrado");
        return mantemAcesso;
    }

    private boolean periodoPagoEmVigor(Assinatura assinatura, Licenca licenca) {
        // ATIVA só existe depois do pagamento confirmado; antes disso a licença é TRIAL
        if (licenca.getStatus() != LicencaStatusEnum.ATIVA
                || licenca.getDataExpiracao() == null
                || !licenca.getDataExpiracao().isAfter(OffsetDateTime.now())) {
            return false;
        }
        // Assinatura já encerrada e licença sem cancelamento: liberação manual posterior, não é período pago
        if (assinatura.getStatus() == AssinaturaStatusEnum.CANCELED && licenca.getDataCancelamento() == null) {
            return false;
        }
        return pagamentoRepository
                .findTopByAssinaturaIdAndStatusInOrderByDataPagamentoDesc(assinatura.getId(), COBRADOS)
                .map(p -> p.getStatus() != PagamentoStatusEnum.REFUNDED)
                .orElse(true);
    }

    /** Cada fatura paga cobre um ano a partir da sua emissão. Nunca encurta nem limita prazo indeterminado. */
    public void estenderPeriodoPago(Licenca licenca, InvoicesListDto.InvoiceDetail fatura) {
        if (!"PAID".equalsIgnoreCase(fatura.getStatus()) || licenca.getDataExpiracao() == null) return;
        try {
            // A emissão, e não a data do aviso: aviso repetido não pode somar mais um ano
            var fim = OffsetDateTime.parse(String.valueOf(fatura.getCreatedAt())).plusYears(1);
            if (fim.isAfter(licenca.getDataExpiracao())) {
                licenca.setDataExpiracao(fim);
                licencaRepository.save(licenca);
                log.info("Licença {} estendida até {} pela fatura {}", licenca.getId(), fim, fatura.getId());
            }
        } catch (DateTimeParseException e) {
            log.error("Fatura {} paga sem data de emissão legível: licença {} não estendida", fatura.getId(), licenca.getId());
        }
    }
}
