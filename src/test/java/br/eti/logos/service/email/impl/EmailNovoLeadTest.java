package br.eti.logos.service.email.impl;

import br.eti.logos.entity.landing.Lead;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class EmailNovoLeadTest {

    @Test
    void enviaOsDadosEscapadosESemQuebraNoAssunto() throws Exception {
        var mensagem = new MimeMessage(Session.getInstance(new Properties()));
        var sender = mock(JavaMailSender.class);
        when(sender.createMimeMessage()).thenReturn(mensagem);
        var service = new EmailServiceImpl(sender);
        ReflectionTestUtils.setField(service, "fromEmail", "de@exemplo.test");
        ReflectionTestUtils.setField(service, "fromName", "i12");

        service.enviarNovoLead("equipe@exemplo.test", Lead.builder()
                .nomeIgreja("Igreja\r\nBcc: x@exemplo.test").nomeResponsavel("<script>x</script>")
                .email("pastor@exemplo.test").telefone("11988887777").build());

        verify(sender).send(mensagem);
        assertThat(mensagem.getAllRecipients()).hasSize(1);
        assertThat(mensagem.getSubject()).isEqualTo("i12 — Novo contato: Igreja Bcc: x@exemplo.test");
        assertThat(mensagem.getContent().toString())
                .contains("&lt;script&gt;", "pastor@exemplo.test", "11988887777")
                .doesNotContain("<script>", "{{");
    }
}
