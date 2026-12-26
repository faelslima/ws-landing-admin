package br.eti.logos.controller.admin;

import br.eti.logos.dto.request.CupomRequestDto;
import br.eti.logos.dto.response.CupomPaginaDto;
import br.eti.logos.dto.response.CupomResponseDto;
import br.eti.logos.service.cupom.CupomService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/admin/pagseguro/coupons")
@RequiredArgsConstructor
public class AdminCupomApi {

    private static final int LIMITE_MAXIMO = 100;

    private final CupomService cupomService;

    @GetMapping
    public ResponseEntity<CupomPaginaDto> listar(
            @RequestParam(required = false) String codigo,
            @RequestParam(defaultValue = "0") int pagina,
            @RequestParam(defaultValue = "20") int limite) {
        return ResponseEntity.ok(cupomService.listar(
                codigo, Math.max(pagina, 0), Math.clamp(limite, 1, LIMITE_MAXIMO)));
    }

    @PostMapping
    public ResponseEntity<CupomResponseDto> criar(@RequestBody @Valid CupomRequestDto request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(cupomService.criar(request));
    }

    @PutMapping("/{cupomId}/activate")
    public ResponseEntity<Void> ativar(@PathVariable String cupomId) {
        cupomService.ativar(cupomId);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{cupomId}/inactivate")
    public ResponseEntity<Void> inativar(@PathVariable String cupomId) {
        cupomService.inativar(cupomId);
        return ResponseEntity.noContent().build();
    }
}
