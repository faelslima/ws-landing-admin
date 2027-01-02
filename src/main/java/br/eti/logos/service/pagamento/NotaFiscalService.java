package br.eti.logos.service.pagamento;

import br.eti.logos.entity.landing.Pagamento;
import br.eti.logos.enums.PagamentoStatusEnum;
import br.eti.logos.repository.PagamentoRepository;
import br.eti.logos.service.arquivo.ArquivoPrivadoService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/** Registro da nota emitida fora do sistema e do PDF dela. O S3 nunca é chamado com o pagamento travado. */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotaFiscalService {

    private static final String PASTA = "notas-fiscais";
    private static final int TAMANHO_MAXIMO = 1024 * 1024;
    private static final byte[] ASSINATURA_PDF = "%PDF-".getBytes(StandardCharsets.US_ASCII);
    private static final Set<PagamentoStatusEnum> RECEBIDOS = Set.of(
            PagamentoStatusEnum.PAID, PagamentoStatusEnum.PARTIALLY_REFUNDED, PagamentoStatusEnum.REFUNDED);

    private final PagamentoRepository pagamentoRepository;
    private final ArquivoPrivadoService arquivos;
    private final TransactionTemplate transacao;

    /** Número vazio desfaz o registro e apaga o PDF. */
    public void registrar(UUID pagamentoId, String numero) {
        var emitida = numero != null && !numero.isBlank();

        var chaveSobrando = alterar(pagamentoId, pagamento -> {
            if (emitida && !RECEBIDOS.contains(pagamento.getStatus())) {
                throw new IllegalStateException("Só pagamentos recebidos podem ter nota fiscal");
            }
            pagamento.setNfNumero(emitida ? numero.trim() : null);
            pagamento.setNfEmitidaEm(emitida ? OffsetDateTime.now() : null);
            return emitida ? null : trocarArquivo(pagamento, null, null);
        });
        arquivos.apagar(chaveSobrando);
        log.info("Nota fiscal {} no pagamento {}", emitida ? "registrada" : "desfeita", pagamentoId);
    }

    public void anexar(UUID pagamentoId, byte[] pdf) {
        if (pdf.length > TAMANHO_MAXIMO) {
            throw new IllegalArgumentException("O PDF deve ter até 1 MB");
        }
        // O conteúdo, e não o tipo informado por quem envia
        if (!Arrays.equals(Arrays.copyOf(pdf, ASSINATURA_PDF.length), ASSINATURA_PDF)) {
            throw new IllegalArgumentException("Envie a nota fiscal em PDF");
        }
        exigirNota(buscar(pagamentoId));

        var novo = arquivos.guardar(PASTA, pdf);
        String anterior;
        try {
            anterior = alterar(pagamentoId, pagamento -> {
                exigirNota(pagamento);
                return trocarArquivo(pagamento, novo.chave(), novo.segredo());
            });
        } catch (RuntimeException e) {
            arquivos.apagar(novo.chave());
            throw e;
        }
        arquivos.apagar(anterior);
        log.info("PDF da nota fiscal guardado no pagamento {}", pagamentoId);
    }

    public byte[] baixar(UUID pagamentoId) {
        var pagamento = buscar(pagamentoId);
        if (pagamento.getNfArquivoChave() == null) {
            throw new IllegalArgumentException("Este pagamento não tem PDF da nota fiscal");
        }
        return arquivos.ler(pagamento.getNfArquivoChave(), pagamento.getNfArquivoSegredo());
    }

    private void exigirNota(Pagamento pagamento) {
        if (pagamento.getNfNumero() == null) {
            throw new IllegalStateException("Registre o número da nota antes de enviar o PDF");
        }
    }

    private String trocarArquivo(Pagamento pagamento, String chave, String segredo) {
        var anterior = pagamento.getNfArquivoChave();
        pagamento.setNfArquivoChave(chave);
        pagamento.setNfArquivoSegredo(segredo);
        return anterior;
    }

    private String alterar(UUID id, Function<Pagamento, String> alteracao) {
        return transacao.execute(s -> {
            var pagamento = pagamentoRepository.travarPorId(id)
                    .orElseThrow(() -> new IllegalArgumentException("Pagamento não encontrado: " + id));
            var chaveSobrando = alteracao.apply(pagamento);
            pagamentoRepository.save(pagamento);
            return chaveSobrando;
        });
    }

    private Pagamento buscar(UUID id) {
        return pagamentoRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Pagamento não encontrado: " + id));
    }
}
