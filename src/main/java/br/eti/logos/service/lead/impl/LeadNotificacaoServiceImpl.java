package br.eti.logos.service.lead.impl;

import br.eti.logos.entity.landing.Lead;
import br.eti.logos.service.email.EmailService;
import br.eti.logos.service.lead.LeadNotificacaoService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class LeadNotificacaoServiceImpl implements LeadNotificacaoService {

    private final EmailService emailService;

    @Value("${lead.notificacao.email}")
    private String destinatario;

    @Override
    public void avisarNovoLead(Lead lead) {
        Thread.ofVirtual().name("aviso-lead-" + lead.getId()).start(() -> {
            try {
                emailService.enviarNovoLead(destinatario, lead);
            } catch (Exception e) {
                log.error("Erro ao avisar a equipe sobre o lead {}", lead.getId(), e);
            }
        });
    }
}
