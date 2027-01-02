package br.eti.logos.service.onboarding.impl;

import br.eti.logos.dto.saga.OnboardingProvisioningEvent;
import br.eti.logos.entity.igreja.Igreja;
import br.eti.logos.entity.landing.Lead;
import br.eti.logos.entity.landing.Licenca;
import br.eti.logos.enums.LeadStatusEnum;
import br.eti.logos.repository.IgrejaRepository;
import br.eti.logos.repository.LeadRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ProvisionamentoServiceImplTest {

    private static final String EMAIL = "a@example.com";

    private final LeadRepository leads = mock(LeadRepository.class);
    private final IgrejaRepository igrejas = mock(IgrejaRepository.class);
    private final RabbitTemplate rabbit = mock(RabbitTemplate.class);
    private final ProvisionamentoServiceImpl service = new ProvisionamentoServiceImpl(leads, igrejas, rabbit);
    private final Licenca licenca = Licenca.builder().igrejaId("NOVA").build();

    @BeforeEach
    void setUp() {
        when(igrejas.findById("NOVA")).thenReturn(Optional.of(
                Igreja.builder().id("NOVA").razaoSocial("Segunda").nomeResponsavel("Ana").telefone("86").cnpj("2").build()));
    }

    @Test
    void segundaIgrejaDoMesmoEmailEProvisionadaSemTocarNaPrimeira() {
        var primeira = Lead.builder().email(EMAIL).nomeIgreja("Primeira").status(LeadStatusEnum.CONVERTIDO).igrejaIdConvertida("VELHA").build();
        when(leads.findTopByEmailOrderByCriadoEmDesc(EMAIL)).thenReturn(Optional.of(primeira));
        assertThat(service.provisionar(licenca, EMAIL)).isTrue();
        assertThat(evento().getRazaoSocial()).isEqualTo("Segunda");
        assertThat(primeira.getIgrejaIdConvertida()).isEqualTo("VELHA");
    }

    @Test
    void usaOsDadosDaIgrejaQuePagouENaoOsDoContato() {
        when(leads.findTopByEmailOrderByCriadoEmDesc(EMAIL)).thenReturn(Optional.of(
                Lead.builder().email(EMAIL).nomeIgreja("Outra").status(LeadStatusEnum.QUALIFICADO).build()));
        service.provisionar(licenca, EMAIL);
        assertThat(evento().getRazaoSocial()).isEqualTo("Segunda");
        assertThat(evento().getCnpj()).isEqualTo("2");
    }

    @Test
    void igrejaJaCriadaNaoRecebeOutroConvite() {
        when(leads.findTopByIgrejaIdConvertidaOrderByCriadoEmDesc("NOVA")).thenReturn(Optional.of(new Lead()));
        assertThat(service.provisionar(licenca, EMAIL)).isFalse();
        verifyNoInteractions(rabbit);
    }

    private OnboardingProvisioningEvent evento() {
        var captor = ArgumentCaptor.forClass(Object.class);
        verify(rabbit, atLeastOnce()).convertAndSend(any(), any(), captor.capture());
        return (OnboardingProvisioningEvent) captor.getValue();
    }
}
