package br.eti.logos.service.lead;

import br.eti.logos.entity.landing.Lead;

public interface LeadNotificacaoService {

    /** Avisa a equipe em segundo plano. Falha no envio nunca afeta o cadastro do lead. */
    void avisarNovoLead(Lead lead);
}
