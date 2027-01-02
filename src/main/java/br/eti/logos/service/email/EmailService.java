package br.eti.logos.service.email;

import br.eti.logos.entity.landing.Lead;

public interface EmailService {

    void send(String to, String subject, String htmlContent);

    void enviarBoasVindas(String to, String nomeIgreja, String nomeResponsavel, String lang);

    void enviarFalhaPagamento(String to, String nomeResponsavel, String planoNome, String retryUrl, String lang);

    void enviarCancelamentoEstorno(String to, String nomeResponsavel, String planoNome, String retryUrl, String lang);

    void enviarReativacao(String to, String nomeResponsavel, String planoNome, String lang);

    /** @param despedida {@code null} quando a assinatura continua (devolução avulsa) */
    void enviarCancelamento(String to, String nomeResponsavel, String planoNome, String assunto,
                            String titulo, String mensagem, String destaque, String despedida);

    void enviarNovoLead(String to, Lead lead);
}
