package br.eti.logos.service.pagamento;

import br.eti.logos.entity.landing.Pagamento;
import br.eti.logos.enums.PagamentoStatusEnum;
import br.eti.logos.repository.PagamentoRepository;
import br.eti.logos.service.arquivo.ArquivoPrivadoService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class NotaFiscalPagamentoTest {

    private static final byte[] PDF = "%PDF-1.7 nota da igreja".getBytes(StandardCharsets.UTF_8);

    private final Map<String, byte[]> bucket = new HashMap<>();
    private final S3Client s3 = mock(S3Client.class);
    private final PagamentoRepository pagamentos = mock(PagamentoRepository.class);
    private final ArquivoPrivadoService arquivos = new ArquivoPrivadoService(s3);
    private final NotaFiscalService service = new NotaFiscalService(pagamentos, arquivos,
            new TransactionTemplate(mock(PlatformTransactionManager.class)));
    private final UUID id = UUID.randomUUID();

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        ReflectionTestUtils.setField(arquivos, "bucket", "b");
        ReflectionTestUtils.setField(arquivos, "ambiente", "teste");
        when(s3.putObject(any(Consumer.class), any(RequestBody.class))).thenAnswer(i -> {
            var r = PutObjectRequest.builder();
            i.<Consumer<PutObjectRequest.Builder>>getArgument(0).accept(r);
            bucket.put(r.build().key(), i.<RequestBody>getArgument(1).contentStreamProvider().newStream().readAllBytes());
            return null;
        });
        when(s3.getObjectAsBytes(any(Consumer.class))).thenAnswer(i -> {
            var r = GetObjectRequest.builder();
            i.<Consumer<GetObjectRequest.Builder>>getArgument(0).accept(r);
            return ResponseBytes.fromByteArray(GetObjectResponse.builder().build(), bucket.get(r.build().key()));
        });
        when(s3.deleteObject(any(Consumer.class))).thenAnswer(i -> {
            var r = DeleteObjectRequest.builder();
            i.<Consumer<DeleteObjectRequest.Builder>>getArgument(0).accept(r);
            bucket.remove(r.build().key());
            return null;
        });
    }

    @Test
    void registraEDesfaz() {
        var pagamento = pagamento(PagamentoStatusEnum.PAID);

        service.registrar(id, " 123 ");
        assertThat(pagamento.getNfNumero()).isEqualTo("123");
        assertThat(pagamento.getNfEmitidaEm()).isNotNull();

        service.registrar(id, " ");
        assertThat(pagamento.getNfNumero()).isNull();
        assertThat(pagamento.getNfEmitidaEm()).isNull();
    }

    @Test
    void recusaPagamentoNaoRecebido() {
        pagamento(PagamentoStatusEnum.PENDING);
        assertThatThrownBy(() -> service.registrar(id, "123")).isInstanceOf(IllegalStateException.class);
        verify(pagamentos, never()).save(any());
    }

    @Test
    void pdfSobeIlegivelEVoltaIgual() {
        pagamento(PagamentoStatusEnum.PAID);
        service.registrar(id, "123");
        service.anexar(id, PDF);

        assertThat(bucket).hasSize(1);
        assertThat(bucket.keySet().iterator().next()).startsWith("teste/notas-fiscais/");
        assertThat(new String(bucket.values().iterator().next(), StandardCharsets.ISO_8859_1)).doesNotContain("PDF", "igreja");
        assertThat(service.baixar(id)).isEqualTo(PDF);
    }

    @Test
    void trocarOuDesfazerNaoDeixaArquivoSobrando() {
        var pagamento = pagamento(PagamentoStatusEnum.PAID);
        service.registrar(id, "123");
        service.anexar(id, PDF);
        service.anexar(id, PDF);
        assertThat(bucket).containsOnlyKeys(pagamento.getNfArquivoChave());

        service.registrar(id, "");
        assertThat(bucket).isEmpty();
        assertThat(pagamento.getNfArquivoChave()).isNull();
        assertThat(pagamento.getNfArquivoSegredo()).isNull();
    }

    @Test
    void recusaArquivoQueNaoServe() {
        pagamento(PagamentoStatusEnum.PAID);
        assertThatThrownBy(() -> service.anexar(id, PDF)).isInstanceOf(IllegalStateException.class);
        service.registrar(id, "123");
        assertThatThrownBy(() -> service.anexar(id, "<html>".getBytes())).hasMessageContaining("PDF");
        assertThatThrownBy(() -> service.anexar(id, new byte[0])).hasMessageContaining("PDF");
        assertThatThrownBy(() -> service.anexar(id, new byte[1024 * 1024 + 1])).hasMessageContaining("1 MB");
        assertThat(bucket).isEmpty();
    }

    @Test
    @SuppressWarnings("unchecked")
    void s3ForaDoArNaoMudaORegistro() {
        var pagamento = pagamento(PagamentoStatusEnum.PAID);
        service.registrar(id, "123");
        doThrow(SdkClientException.create("sem credencial")).when(s3).putObject(any(Consumer.class), any(RequestBody.class));

        assertThatThrownBy(() -> service.anexar(id, PDF)).isInstanceOf(IllegalStateException.class)
                .hasMessageNotContaining("credencial");
        assertThat(pagamento.getNfNumero()).isEqualTo("123");
        assertThat(pagamento.getNfArquivoChave()).isNull();
    }

    private Pagamento pagamento(PagamentoStatusEnum status) {
        var pagamento = Pagamento.builder().id(id).status(status).build();
        when(pagamentos.travarPorId(id)).thenReturn(Optional.of(pagamento));
        when(pagamentos.findById(id)).thenReturn(Optional.of(pagamento));
        return pagamento;
    }
}
