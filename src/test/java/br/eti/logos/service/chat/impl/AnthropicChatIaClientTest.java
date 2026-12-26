package br.eti.logos.service.chat.impl;

import br.eti.logos.core.exception.ChatIndisponivelException;
import br.eti.logos.dto.request.ChatMensagemDto;
import br.eti.logos.enums.ChatAcaoEnum;
import br.eti.logos.enums.ChatPapelEnum;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Exercita o SDK real contra um servidor HTTP local: não acessa a internet nem gasta créditos. */
class AnthropicChatIaClientTest {

    private static final List<ChatMensagemDto> CONVERSA =
            List.of(new ChatMensagemDto(ChatPapelEnum.USUARIO, "Quanto custa?"));

    private final AtomicReference<String> corpoRecebido = new AtomicReference<>();
    private HttpServer server;
    private AnthropicChatIaClient client;
    private int status = 200;
    private String resposta;

    @BeforeEach
    void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/v1/messages", exchange -> {
            corpoRecebido.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            var bytes = resposta.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        client = new AnthropicChatIaClient("chave-teste",
                "http://127.0.0.1:" + server.getAddress().getPort(), "claude-haiku-5-5");
    }

    @AfterEach
    void tearDown() {
        client.fechar();
        server.stop(0);
    }

    @Test
    void enviaSchemaEInterpretaResposta() throws Exception {
        resposta = mensagem("end_turn",
                "{\\\"resposta\\\":\\\"Olá\\\",\\\"acao\\\":\\\"VER_PLANOS\\\",\\\"planoCodigo\\\":\\\"\\\"}");

        var r = client.gerar("sistema", CONVERSA);

        assertThat(r.resposta()).isEqualTo("Olá");
        assertThat(r.acao()).isEqualTo(ChatAcaoEnum.VER_PLANOS);
        var json = new ObjectMapper().readTree(corpoRecebido.get());
        assertThat(json.path("model").asText()).isEqualTo("claude-haiku-5-5");
        assertThat(json.path("system").asText()).isEqualTo("sistema");
        assertThat(json.at("/output_config/effort").asText()).isEqualTo("low");
        assertThat(json.at("/output_config/format/type").asText()).isEqualTo("json_schema");
        assertThat(json.at("/output_config/format/schema/properties/acao").toString()).contains("FALAR_COM_EQUIPE");
        assertThat(json.at("/messages/0/role").asText()).isEqualTo("user");
    }

    @Test
    void recusaOuCorteViramIndisponivel() {
        resposta = mensagem("refusal", "");
        assertThatThrownBy(() -> client.gerar("s", CONVERSA)).isInstanceOf(ChatIndisponivelException.class);
        resposta = mensagem("max_tokens", "{");
        assertThatThrownBy(() -> client.gerar("s", CONVERSA)).isInstanceOf(ChatIndisponivelException.class);
    }

    @Test
    void jsonInvalidoViraIndisponivel() {
        resposta = mensagem("end_turn", "nao eh json");
        assertThatThrownBy(() -> client.gerar("s", CONVERSA)).isInstanceOf(ChatIndisponivelException.class);
    }

    @Test
    void erroHttpViraIndisponivel() {
        status = 401;
        resposta = "{\"type\":\"error\",\"error\":{\"type\":\"authentication_error\",\"message\":\"x\"}}";
        assertThatThrownBy(() -> client.gerar("s", CONVERSA))
                .isInstanceOf(ChatIndisponivelException.class).hasMessageContaining("401");
    }

    @Test
    void semChaveNaoFicaConfigurado() {
        assertThat(new AnthropicChatIaClient("", "http://localhost", "m").isConfigurado()).isFalse();
    }

    private static String mensagem(String stopReason, String texto) {
        return """
                {"id":"msg_1","type":"message","role":"assistant","model":"claude-haiku-5-5",
                 "content":[{"type":"thinking","thinking":"","signature":"s"},{"type":"text","text":"%s"}],
                 "stop_reason":"%s","stop_sequence":null,"usage":{"input_tokens":10,"output_tokens":5}}
                """.formatted(texto, stopReason);
    }
}
