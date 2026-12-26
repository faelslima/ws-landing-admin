package br.eti.logos.controller.publico;

import br.eti.logos.core.util.ClientIpUtil;
import br.eti.logos.dto.request.CupomValidarRequestDto;
import br.eti.logos.dto.response.CupomAplicadoDto;
import br.eti.logos.service.cupom.CupomService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/public/cupons")
@RequiredArgsConstructor
public class PublicCupomApi {

    private final CupomService cupomService;

    @PostMapping("/validar")
    public ResponseEntity<CupomAplicadoDto> validar(
            @RequestBody @Valid CupomValidarRequestDto request, HttpServletRequest httpRequest) {
        return ResponseEntity.ok(cupomService.simular(request, ClientIpUtil.resolver(httpRequest)));
    }
}
