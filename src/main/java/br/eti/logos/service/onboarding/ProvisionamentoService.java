package br.eti.logos.service.onboarding;

import br.eti.logos.entity.landing.Licenca;

public interface ProvisionamentoService {

    /**
     * Cria no i12 a igreja que pagou, uma única vez. A regra é por igreja, não por e-mail:
     * o mesmo responsável pode contratar mais de uma.
     *
     * @return false quando a igreja já existe no i12
     */
    boolean provisionar(Licenca licenca, String emailCliente);

    boolean jaProvisionada(String igrejaId);
}
