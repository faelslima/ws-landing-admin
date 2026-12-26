package br.eti.logos.controller.publico;

import br.eti.logos.core.config.GlobalExceptionHandler;
import br.eti.logos.core.exception.ChatIndisponivelException;
import br.eti.logos.core.exception.LimiteChatExcedidoException;
import br.eti.logos.dto.response.ChatResponseDto;
import br.eti.logos.enums.ChatAcaoEnum;
import br.eti.logos.service.audit.LogErroService;
import br.eti.logos.service.chat.ChatService;
import br.eti.logos.service.i18n.MessageTranslationService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PublicChatApiTest {

    private static final String VALIDO = "{\"mensagens\":[{\"papel\":\"USUARIO\",\"conteudo\":\"oi\"}],\"lang\":\"pt\"}";

    private final ChatService service = mock(ChatService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new PublicChatApi(service))
            .setControllerAdvice(new GlobalExceptionHandler(
                    new ObjectMapper(), new MessageTranslationService(), mock(LogErroService.class)))
            .build();

    @Test
    void respondeEUsaOIpAcrescentadoPeloProxy() throws Exception {
        when(service.responder(any(), any())).thenReturn(
                ChatResponseDto.builder().resposta("Olá").acao(ChatAcaoEnum.NENHUMA).build());
        mvc.perform(chamar(VALIDO).header("X-Forwarded-For", "9.9.9.9, 200.1.1.1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resposta").value("Olá"))
                .andExpect(jsonPath("$.acao").value("NENHUMA"));
        verify(service).responder(any(), eq("200.1.1.1"));
    }

    @Test
    void ignoraCabecalhoForjadoEmConexaoDireta() throws Exception {
        mvc.perform(chamar(VALIDO).header("X-Forwarded-For", "9.9.9.9").with(r -> {
            r.setRemoteAddr("200.2.2.2");
            return r;
        }));
        verify(service).responder(any(), eq("200.2.2.2"));
    }

    @Test
    void rejeitaEntradaInvalida() throws Exception {
        mvc.perform(chamar("{\"mensagens\":[]}")).andExpect(status().isBadRequest());
        mvc.perform(chamar("{\"mensagens\":[{\"papel\":\"USUARIO\",\"conteudo\":\"" + "a".repeat(2001) + "\"}]}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void mapeiaLimiteEIndisponibilidade() throws Exception {
        when(service.responder(any(), any()))
                .thenThrow(new LimiteChatExcedidoException("x"))
                .thenThrow(new ChatIndisponivelException("detalhe interno"));
        mvc.perform(chamar(VALIDO)).andExpect(status().isTooManyRequests());
        mvc.perform(chamar(VALIDO)).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("Assistente temporariamente indisponível."));
    }

    private static MockHttpServletRequestBuilder chamar(String corpo) {
        return post("/public/chat").contentType(MediaType.APPLICATION_JSON).content(corpo);
    }
}
