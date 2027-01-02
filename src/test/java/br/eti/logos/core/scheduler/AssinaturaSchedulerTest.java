package br.eti.logos.core.scheduler;

import br.eti.logos.repository.AssinaturaRepository;
import br.eti.logos.service.pagbank.WebhookProcessorService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AssinaturaSchedulerTest {

    @Test
    void erroEmUmaAssinaturaNaoImpedeAsOutras() {
        var assinaturas = mock(AssinaturaRepository.class);
        var servico = mock(WebhookProcessorService.class);
        when(assinaturas.findSubscriptionIdsPorStatusDesde(any(), any())).thenReturn(List.of("SUBS_1", "SUBS_2"));
        doThrow(new IllegalStateException("fora do ar")).when(servico).conferirPagamentoPendente("SUBS_1");
        new AssinaturaScheduler(assinaturas, servico).conferirPendentes();
        verify(servico).conferirPagamentoPendente("SUBS_2");
    }
}
