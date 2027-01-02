package br.eti.logos.controller.admin;

import br.eti.logos.dto.request.NotaFiscalRequestDto;
import br.eti.logos.dto.request.RefundRequestDto;
import br.eti.logos.dto.response.PagamentoResponseDto;
import br.eti.logos.enums.PagamentoStatusEnum;
import br.eti.logos.service.pagamento.DevolucaoService;
import br.eti.logos.service.pagamento.NotaFiscalService;
import br.eti.logos.service.pagamento.PagamentoService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/admin/pagamentos")
@RequiredArgsConstructor
public class AdminPagamentoApi {

    private final PagamentoService pagamentoService;
    private final DevolucaoService devolucaoService;
    private final NotaFiscalService notaFiscalService;

    @GetMapping

    public ResponseEntity<Page<PagamentoResponseDto>> listar(
            @RequestParam(required = false) PagamentoStatusEnum status,
            Pageable pageable) {
        return ResponseEntity.ok(pagamentoService.listar(status, pageable));
    }

    @GetMapping("/sem-nota-fiscal")
    public ResponseEntity<Page<PagamentoResponseDto>> listarSemNotaFiscal(Pageable pageable) {
        return ResponseEntity.ok(pagamentoService.listarSemNotaFiscal(pageable));
    }

    @PutMapping("/{id}/nota-fiscal")
    public ResponseEntity<Void> registrarNotaFiscal(@PathVariable UUID id, @RequestBody @Valid NotaFiscalRequestDto request) {
        notaFiscalService.registrar(id, request.getNumero());
        return ResponseEntity.ok().build();
    }

    @PostMapping(value = "/{id}/nota-fiscal/arquivo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Void> anexarNotaFiscal(@PathVariable UUID id, @RequestParam("arquivo") MultipartFile arquivo) throws IOException {
        notaFiscalService.anexar(id, arquivo.getBytes());
        return ResponseEntity.ok().build();
    }

    @GetMapping("/{id}/nota-fiscal/arquivo")
    public ResponseEntity<byte[]> baixarNotaFiscal(@PathVariable UUID id) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"nota-fiscal.pdf\"")
                .contentType(MediaType.APPLICATION_PDF)
                .body(notaFiscalService.baixar(id));
    }

    @GetMapping("/igreja/{igrejaId}")

    public ResponseEntity<Page<PagamentoResponseDto>> listarPorIgreja(
            @PathVariable UUID igrejaId, Pageable pageable) {
        return ResponseEntity.ok(pagamentoService.listarPorIgreja(igrejaId, pageable));
    }

    @GetMapping("/{id}")

    public ResponseEntity<PagamentoResponseDto> buscar(@PathVariable UUID id) {
        return ResponseEntity.ok(pagamentoService.buscarPorId(id));
    }

    @PostMapping("/estorno")

    public ResponseEntity<Void> estornar(@RequestBody @Valid RefundRequestDto request) {
        devolucaoService.estornar(request);
        return ResponseEntity.ok().build();
    }

    @PutMapping("/{id}/cancelar")

    public ResponseEntity<Void> cancelar(@PathVariable UUID id, @RequestBody Map<String, String> body) {
        pagamentoService.cancelar(id, body.get("motivo"));
        return ResponseEntity.ok().build();
    }

    @PostMapping("/{id}/retentar")

    public ResponseEntity<Void> retentar(@PathVariable UUID id) {
        pagamentoService.retentarCobranca(id);
        return ResponseEntity.ok().build();
    }
}
