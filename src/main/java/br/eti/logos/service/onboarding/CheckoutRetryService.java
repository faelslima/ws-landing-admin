package br.eti.logos.service.onboarding;

import br.eti.logos.dto.response.CheckoutResultadoDto;
import br.eti.logos.dto.request.CheckoutRetryRequestDto;
import br.eti.logos.dto.response.CheckoutRetryInfoDto;
import br.eti.logos.entity.landing.Assinatura;

public interface CheckoutRetryService {

    CheckoutRetryInfoDto buscarInfoRetry(String token);

    CheckoutResultadoDto executarRetry(String token, CheckoutRetryRequestDto request);

    /** Marca a assinatura como vencida, envia o link por e-mail e devolve o token da nova tentativa. */
    String registrarRecusa(Assinatura assinatura);

    String gerarTokenParaAssinatura(Assinatura assinatura);
}
