package br.eti.logos.controller.publico;

import br.eti.logos.core.config.GlobalExceptionHandler;
import br.eti.logos.core.exception.CupomInvalidoException;
import br.eti.logos.enums.CupomErroEnum;
import br.eti.logos.service.audit.LogErroService;
import br.eti.logos.service.cupom.CupomService;
import br.eti.logos.service.i18n.MessageTranslationService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PublicCupomApiTest {

    private final CupomService service = mock(CupomService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new PublicCupomApi(service))
            .setControllerAdvice(new GlobalExceptionHandler(
                    new ObjectMapper(), new MessageTranslationService(), mock(LogErroService.class)))
            .build();

    @Test
    void devolveOCodigoDoErroParaOFrontendTraduzir() throws Exception {
        when(service.simular(any(), any()))
                .thenThrow(new CupomInvalidoException(CupomErroEnum.EXPIRADO))
                .thenThrow(new CupomInvalidoException(CupomErroEnum.MUITAS_TENTATIVAS));
        var corpo = "{\"codigo\":\"PROMO\",\"planoId\":\"" + UUID.randomUUID() + "\"}";
        mvc.perform(post("/public/cupons/validar").contentType(MediaType.APPLICATION_JSON).content(corpo))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.codigo").value("EXPIRADO"));
        mvc.perform(post("/public/cupons/validar").contentType(MediaType.APPLICATION_JSON).content(corpo))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void exigeCodigoEPlano() throws Exception {
        mvc.perform(post("/public/cupons/validar").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }
}
