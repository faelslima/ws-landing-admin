package br.eti.logos.core.scheduler;

import br.eti.logos.enums.AssinaturaStatusEnum;
import br.eti.logos.repository.AssinaturaRepository;
import br.eti.logos.service.pagbank.WebhookProcessorService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;

/** O aviso do PagBank pode se perder ou chegar antes de o checkout gravar: quem pagou não pode ficar sem acesso. */
@Slf4j
@Component
@RequiredArgsConstructor
public class AssinaturaScheduler {

    private static final int DIAS_CONFERINDO = 7;

    private final AssinaturaRepository assinaturaRepository;
    private final WebhookProcessorService webhookProcessorService;

    @Scheduled(initialDelayString = "${assinatura.pendentes.intervalo-ms:120000}",
            fixedDelayString = "${assinatura.pendentes.intervalo-ms:120000}")
    public void conferirPendentes() {
        var pendentes = assinaturaRepository.findSubscriptionIdsPorStatusDesde(
                AssinaturaStatusEnum.PENDING, OffsetDateTime.now().minusDays(DIAS_CONFERINDO));
        for (var subscriptionId : pendentes) {
            try {
                webhookProcessorService.conferirPagamentoPendente(subscriptionId);
            } catch (Exception e) {
                log.warn("Não foi possível conferir a subscription {}: {}", subscriptionId, e.getMessage());
            }
        }
    }
}
