package br.eti.logos.controller.publico;

import br.eti.logos.dto.request.CheckoutRequestDto;
import br.eti.logos.dto.request.CheckoutRetryRequestDto;
import br.eti.logos.dto.request.LeadRequestDto;
import br.eti.logos.dto.response.CheckoutResultadoDto;
import br.eti.logos.dto.response.CheckoutRetryInfoDto;
import br.eti.logos.dto.response.PlanoResponseDto;
import br.eti.logos.service.lead.LeadNotificacaoService;
import br.eti.logos.service.onboarding.CheckoutRetryService;
import br.eti.logos.service.onboarding.OnboardingService;
import br.eti.logos.service.plano.PlanoService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/public")
@RequiredArgsConstructor
public class PublicLeadApi {

    private final OnboardingService onboardingService;
    private final PlanoService planoService;
    private final CheckoutRetryService checkoutRetryService;
    private final LeadNotificacaoService leadNotificacaoService;

    @PostMapping("/leads")
    public ResponseEntity<Void> registrarLead(@RequestBody @Valid LeadRequestDto request) {
        var lead = onboardingService.registrarLead(request);
        leadNotificacaoService.avisarNovoLead(lead);
        return ResponseEntity.ok().build();
    }

    @GetMapping("/planos")
    public ResponseEntity<List<PlanoResponseDto>> listarPlanos() {
        return ResponseEntity.ok(planoService.listarPlanosAtivos());
    }

    @PostMapping("/checkout")
    public ResponseEntity<CheckoutResultadoDto> checkout(@RequestBody @Valid CheckoutRequestDto request) {
        return ResponseEntity.ok(onboardingService.iniciarCheckout(request));
    }

    @GetMapping("/checkout/retry/{token}")
    public ResponseEntity<CheckoutRetryInfoDto> buscarInfoRetry(@PathVariable String token) {
        return ResponseEntity.ok(checkoutRetryService.buscarInfoRetry(token));
    }

    @PostMapping("/checkout/retry/{token}")
    public ResponseEntity<CheckoutResultadoDto> executarRetry(
            @PathVariable String token,
            @RequestBody @Valid CheckoutRetryRequestDto request) {
        return ResponseEntity.ok(checkoutRetryService.executarRetry(token, request));
    }
}
