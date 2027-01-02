package br.eti.logos.service.licenca;

import br.eti.logos.entity.landing.Assinatura;
import br.eti.logos.entity.landing.Lead;
import br.eti.logos.repository.LeadRepository;
import br.eti.logos.service.email.EmailService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** E-mails ao cliente sobre cancelamento e devolução. Falha no envio nunca desfaz a operação. */
@Slf4j
@Component
@RequiredArgsConstructor
public class AvisoCancelamento {

    private static final DateTimeFormatter DIA = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final ZoneId FUSO = ZoneId.of("America/Sao_Paulo");

    private final LeadRepository leadRepository;
    private final EmailService emailService;

    public void renovacaoCancelada(Assinatura assinatura, OffsetDateTime acessoAte) {
        enviar(assinatura, "i12 — Renovação cancelada", "Que pena que você não vai renovar",
                "A renovação da sua assinatura foi cancelada. Não haverá nova cobrança.",
                "Sua igreja continua usando o i12 normalmente até "
                        + acessoAte.atZoneSameInstant(FUSO).format(DIA) + ".",
                "Ainda temos muita coisa incrível para construir juntos. Se mudar de ideia, agora ou mais para a frente, é só chamar.");
    }

    public void devolucao(Assinatura assinatura, BigDecimal valor, boolean noCartao, boolean acessoEncerrado) {
        var reais = NumberFormat.getCurrencyInstance(Locale.of("pt", "BR")).format(valor).replace('\u00a0', ' ');
        var destaque = noCartao
                ? "O valor de " + reais + " foi estornado no cartão usado na compra. O prazo para aparecer na fatura depende do banco emissor."
                : "O valor devolvido foi de " + reais + ". Se você não o localizar, fale com a nossa equipe.";
        if (acessoEncerrado) {
            enviar(assinatura, "i12 — Assinatura cancelada e valor devolvido", "Que pena ver você partir",
                    "Sua assinatura foi cancelada e o acesso da igreja ao i12 foi encerrado. Não haverá nova cobrança.", destaque,
                    "Foi uma alegria caminhar com a sua igreja, e ainda tínhamos muita coisa incrível para construir juntos. "
                            + "A porta continua aberta: você pode voltar quando quiser.");
        } else {
            enviar(assinatura, "i12 — Valor devolvido", "Devolvemos um valor para você",
                    "Fizemos uma devolução referente à sua assinatura. Seu plano e seu acesso não mudam.", destaque, null);
        }
    }

    private void enviar(Assinatura assinatura, String assunto, String titulo, String mensagem, String destaque, String despedida) {
        var email = assinatura.getEmailCliente();
        if (email == null || email.isBlank()) {
            log.warn("Assinatura {} sem e-mail: cliente não avisado ({})", assinatura.getId(), assunto);
            return;
        }
        // Lê tudo agora: depois do commit a sessão do banco já terminou
        var licenca = assinatura.getLicenca();
        var nome = leadRepository.findTopByIgrejaIdConvertidaOrderByCriadoEmDesc(licenca.getIgrejaId())
                .or(() -> leadRepository.findTopByEmailOrderByCriadoEmDesc(email))
                .map(Lead::getNomeResponsavel).orElse(null);
        var plano = licenca.getPlano() != null ? licenca.getPlano().getNome() : null;
        var assinaturaId = assinatura.getId();

        depoisDoCommit(() -> Thread.ofVirtual().name("aviso-cancelamento-" + assinaturaId).start(() -> {
            try {
                emailService.enviarCancelamento(email, nome, plano, assunto, titulo, mensagem, destaque, despedida);
            } catch (Exception e) {
                log.error("Cliente não avisado do cancelamento da assinatura {}: {}", assinaturaId, e.getMessage());
            }
        }));
    }

    private void depoisDoCommit(Runnable acao) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            acao.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                acao.run();
            }
        });
    }
}
