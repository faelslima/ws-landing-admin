package br.eti.logos.service.onboarding.impl;

import br.eti.logos.dto.saga.OnboardingProvisioningEvent;
import br.eti.logos.entity.landing.Lead;
import br.eti.logos.entity.landing.Licenca;
import br.eti.logos.enums.LeadStatusEnum;
import br.eti.logos.repository.IgrejaRepository;
import br.eti.logos.repository.LeadRepository;
import br.eti.logos.service.onboarding.ProvisionamentoService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;

@Slf4j
@Service
@RequiredArgsConstructor
public class ProvisionamentoServiceImpl implements ProvisionamentoService {

    private final LeadRepository leadRepository;
    private final IgrejaRepository igrejaRepository;
    private final RabbitTemplate rabbitTemplate;

    @Value("${rabbitmq.landing.exchange}")
    private String exchange;

    @Value("${rabbitmq.landing.saga.provisioning.routing.key}")
    private String sagaProvisioningRoutingKey;

    @Override
    public boolean jaProvisionada(String igrejaId) {
        return leadRepository.findTopByIgrejaIdConvertidaOrderByCriadoEmDesc(igrejaId).isPresent();
    }

    @Override
    public boolean provisionar(Licenca licenca, String emailCliente) {
        if (jaProvisionada(licenca.getIgrejaId())) return false;

        // Contato já convertido pertence a outra igreja do mesmo responsável
        var lead = leadRepository.findTopByEmailOrderByCriadoEmDesc(emailCliente)
                .filter(l -> l.getStatus() != LeadStatusEnum.CONVERTIDO)
                .orElseGet(() -> Lead.builder().email(emailCliente).build());

        // Vale o que foi informado na contratação: o contato pode ser antigo ou de outra igreja
        igrejaRepository.findById(licenca.getIgrejaId()).ifPresent(igreja -> {
            lead.setNomeIgreja(igreja.getRazaoSocial());
            lead.setNomeResponsavel(igreja.getNomeResponsavel());
            lead.setTelefone(igreja.getTelefone());
            lead.setCnpj(igreja.getCnpj());
        });

        lead.setStatus(LeadStatusEnum.CONVERTIDO);
        lead.setIgrejaIdConvertida(licenca.getIgrejaId());
        lead.setDataConversao(OffsetDateTime.now());
        leadRepository.save(lead);

        publicar(licenca, lead);
        return true;
    }

    private void publicar(Licenca licenca, Lead lead) {
        try {
            var plano = licenca.getPlano();
            var event = OnboardingProvisioningEvent.builder()
                    .igrejaId(licenca.getIgrejaId())
                    .razaoSocial(lead.getNomeIgreja())
                    .nomeFantasia(lead.getNomeIgreja())
                    .cnpj(lead.getCnpj())
                    .email(lead.getEmail())
                    .telefone(lead.getTelefone())
                    .nomeResponsavel(lead.getNomeResponsavel())
                    .planoNome(plano != null ? plano.getNome() : null)
                    .licencaId(licenca.getId() != null ? licenca.getId().toString() : null)
                    .limiteUsuarios(plano != null ? plano.getLimiteUsuarios() : null)
                    .lang("pt")
                    .build();
            rabbitTemplate.convertAndSend(exchange, sagaProvisioningRoutingKey, event);
            log.info("Evento de provisionamento publicado: igrejaId={}", licenca.getIgrejaId());
        } catch (Exception e) {
            log.error("Falha ao publicar provisionamento para igrejaId={}: {}", licenca.getIgrejaId(), e.getMessage());
        }
    }
}
