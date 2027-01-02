package br.eti.logos.service.arquivo;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;

/**
 * Arquivos privados no S3, no mesmo padrão do ws-eventos: o bucket é servido por CDN,
 * então o conteúdo sobe criptografado (AES-256-GCM) e o segredo fica só no banco.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ArquivoPrivadoService {

    private static final int BYTES_CHAVE = 32;
    private static final int BYTES_IV = 12;
    private static final int BITS_TAG = 128;
    private static final SecureRandom ALEATORIO = new SecureRandom();

    private final S3Client s3;

    @Value("${aws.s3.bucket}")
    private String bucket;

    @Value("${app.env}")
    private String ambiente;

    public record Guardado(String chave, String segredo) {
    }

    public Guardado guardar(String pasta, byte[] conteudo) {
        var chave = "%s/%s/%s".formatted(ambiente, pasta, UUID.randomUUID());
        var segredo = new byte[BYTES_CHAVE];
        ALEATORIO.nextBytes(segredo);
        try {
            var cifrado = cifrar(conteudo, segredo, chave);
            s3.putObject(r -> r.bucket(bucket).key(chave).contentType(MediaType.APPLICATION_OCTET_STREAM_VALUE),
                    RequestBody.fromBytes(cifrado));
        } catch (SdkException | GeneralSecurityException e) {
            log.error("Arquivo não enviado ao S3: {}", e.getMessage());
            throw new IllegalStateException("Não foi possível guardar o arquivo agora. Tente novamente mais tarde");
        }
        return new Guardado(chave, Base64.getEncoder().encodeToString(segredo));
    }

    public byte[] ler(String chave, String segredo) {
        try {
            var cifrado = s3.getObjectAsBytes(r -> r.bucket(bucket).key(chave)).asByteArray();
            return cifra(Cipher.DECRYPT_MODE, Base64.getDecoder().decode(segredo), Arrays.copyOf(cifrado, BYTES_IV), chave)
                    .doFinal(cifrado, BYTES_IV, cifrado.length - BYTES_IV);
        } catch (SdkException | GeneralSecurityException e) {
            log.error("Arquivo não lido do S3: chave={} motivo={}", chave, e.getMessage());
            throw new IllegalStateException("O arquivo não está disponível agora. Tente novamente mais tarde");
        }
    }

    /** Falha não interrompe quem chamou: sem o segredo, o que sobrar no S3 é ilegível. */
    public void apagar(String chave) {
        if (chave == null) return;
        try {
            s3.deleteObject(r -> r.bucket(bucket).key(chave));
        } catch (SdkException e) {
            log.warn("Arquivo não removido do S3: chave={} motivo={}", chave, e.getMessage());
        }
    }

    private static byte[] cifrar(byte[] conteudo, byte[] segredo, String chave) throws GeneralSecurityException {
        var iv = new byte[BYTES_IV];
        ALEATORIO.nextBytes(iv);
        var cifra = cifra(Cipher.ENCRYPT_MODE, segredo, iv, chave);
        var saida = Arrays.copyOf(iv, BYTES_IV + cifra.getOutputSize(conteudo.length));
        cifra.doFinal(conteudo, 0, conteudo.length, saida, BYTES_IV);
        return saida;
    }

    private static Cipher cifra(int modo, byte[] segredo, byte[] iv, String chave) throws GeneralSecurityException {
        var cifra = Cipher.getInstance("AES/GCM/NoPadding");
        cifra.init(modo, new SecretKeySpec(segredo, "AES"), new GCMParameterSpec(BITS_TAG, iv));
        cifra.updateAAD(chave.getBytes(StandardCharsets.UTF_8));
        return cifra;
    }
}
