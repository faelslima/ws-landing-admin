package br.eti.logos.service.licenca;

import br.eti.logos.entity.landing.Assinatura;
import br.eti.logos.entity.landing.Lead;
import br.eti.logos.entity.landing.Licenca;
import br.eti.logos.entity.landing.Plano;
import br.eti.logos.repository.LeadRepository;
import br.eti.logos.service.email.impl.EmailServiceImpl;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.util.HtmlUtils;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AvisoCancelamentoTest {

    private final MimeMessage mensagem = new MimeMessage(Session.getInstance(new Properties()));
    private final JavaMailSender sender = mock(JavaMailSender.class);
    private final LeadRepository leads = mock(LeadRepository.class);
    private final EmailServiceImpl email = new EmailServiceImpl(sender);
    private final AvisoCancelamento aviso = new AvisoCancelamento(leads, email);
    private final Assinatura assinatura = Assinatura.builder().emailCliente("pastor@example.com")
            .licenca(Licenca.builder().igrejaId("IGREJA").plano(Plano.builder().nome("LIGHT").build()).build()).build();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(email, "fromEmail", "de@example.com");
        ReflectionTestUtils.setField(email, "fromName", "i12");
        when(sender.createMimeMessage()).thenReturn(mensagem);
        when(leads.findTopByIgrejaIdConvertidaOrderByCriadoEmDesc("IGREJA"))
                .thenReturn(Optional.of(Lead.builder().nomeResponsavel("<b>Ana</b>").build()));
    }

    @Test
    void renovacaoCanceladaInformaAteQuandoUsar() throws Exception {
        aviso.renovacaoCancelada(assinatura, OffsetDateTime.parse("2027-09-04T02:05:00Z"));
        assertThat(corpo()).contains("até 03/09/2027", "LIGHT", "<b>Ana</b>").doesNotContain("{{");
        assertThat(mensagem.getContent().toString()).contains("&lt;b&gt;Ana").doesNotContain("<b>Ana");
        assertThat(mensagem.getSubject()).isEqualTo("i12 — Renovação cancelada");
    }

    @Test
    void devolucaoInformaValorEDestino() throws Exception {
        aviso.devolucao(assinatura, new BigDecimal("1227.00"), true, true);
        assertThat(corpo()).contains("R$ 1.227,00", "estornado no cart", "acesso da igreja", "Que pena", "Quero continuar").doesNotContain("{{");
    }

    @Test
    void devolucaoAvulsaNaoSeDespedeDeQuemContinua() throws Exception {
        aviso.devolucao(assinatura, BigDecimal.TEN, false, false);
        assertThat(corpo()).contains("R$ 10,00", "não mudam").doesNotContain("Que pena", "Quero continuar", "{{");
    }

    @Test
    void soEnviaDepoisDoCommit() {
        TransactionSynchronizationManager.initSynchronization();
        try {
            aviso.devolucao(assinatura, BigDecimal.TEN, false, true);
            verify(sender, after(200).never()).send(any(MimeMessage.class));
            TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
            verify(sender, timeout(3000)).send(mensagem);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void semEmailOuComEnvioForaDoArNaoQuebra() {
        doThrow(new MailSendException("fora do ar")).when(sender).send(any(MimeMessage.class));
        assertThatCode(() -> aviso.devolucao(assinatura, BigDecimal.TEN, false, true)).doesNotThrowAnyException();
        verify(sender, timeout(3000)).send(mensagem);
        assinatura.setEmailCliente(null);
        assertThatCode(() -> aviso.devolucao(assinatura, BigDecimal.TEN, false, true)).doesNotThrowAnyException();
    }

    private String corpo() throws Exception {
        verify(sender, timeout(3000)).send(mensagem);
        return HtmlUtils.htmlUnescape(mensagem.getContent().toString());
    }
}
