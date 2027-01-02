package br.eti.logos.service.pagbank;

public interface WebhookProcessorService {

    void processarWebhook(String payloadSignature, String payload);

    void processarEventoAsync(String payload);

    /** Confere no PagBank uma assinatura ainda sem resposta do pagamento e libera ou avisa a recusa. */
    void conferirPagamentoPendente(String subscriptionId);
}
