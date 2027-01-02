package br.eti.logos.controller.publico;

import br.eti.logos.entity.landing.Lead;
import br.eti.logos.service.email.EmailService;
import br.eti.logos.service.lead.impl.LeadNotificacaoServiceImpl;
import br.eti.logos.service.onboarding.CheckoutRetryService;
import br.eti.logos.service.onboarding.OnboardingService;
import br.eti.logos.service.plano.PlanoService;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PublicLeadApiTest {

    @Test
    void avisaAEquipeEFalhaNoEmailNaoDerrubaOCadastro() throws Exception {
        var lead = Lead.builder().nomeIgreja("Igreja").build();
        var onboarding = mock(OnboardingService.class);
        when(onboarding.registrarLead(any())).thenReturn(lead);
        var email = mock(EmailService.class);
        doThrow(new IllegalStateException("smtp fora")).when(email).enviarNovoLead(any(), any());
        var aviso = new LeadNotificacaoServiceImpl(email);
        ReflectionTestUtils.setField(aviso, "destinatario", "equipe@exemplo.test");
        var mvc = MockMvcBuilders.standaloneSetup(new PublicLeadApi(onboarding, mock(PlanoService.class),
                mock(CheckoutRetryService.class), aviso)).build();

        mvc.perform(post("/public/leads").contentType(MediaType.APPLICATION_JSON).content("""
                {"nomeIgreja":"Igreja","nomeResponsavel":"Pastor","email":"p@exemplo.test","telefone":"11988887777"}"""))
                .andExpect(status().isOk());
        verify(email, timeout(2000)).enviarNovoLead("equipe@exemplo.test", lead);
    }
}
