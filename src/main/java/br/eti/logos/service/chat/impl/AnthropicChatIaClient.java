package br.eti.logos.service.chat.impl;

import br.eti.logos.core.exception.ChatIndisponivelException;
import br.eti.logos.dto.request.ChatMensagemDto;
import br.eti.logos.enums.ChatPapelEnum;
import br.eti.logos.service.chat.ChatIaClient;
import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.errors.AnthropicException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.StopReason;
import com.anthropic.models.messages.StructuredOutputConfig;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;

@Slf4j
@Component
public class AnthropicChatIaClient implements ChatIaClient {

    /** Inclui os tokens de raciocínio, por isso fica bem acima do tamanho da resposta. */
    private static final long MAX_TOKENS = 3000L;

    private final AnthropicClient client;
    private final String modelo;

    public AnthropicChatIaClient(
            @Value("${chat.anthropic.api-key:}") String apiKey,
            @Value("${chat.anthropic.base-url:https://api.anthropic.com}") String baseUrl,
            @Value("${chat.anthropic.model:claude-haiku-5-5}") String modelo) {
        this.modelo = modelo;
        // Sem chave a aplicação sobe normalmente e só o chat fica indisponível
        this.client = apiKey.isBlank() ? null : AnthropicOkHttpClient.builder()
                .apiKey(apiKey)
                .baseUrl(baseUrl)
                .timeout(Duration.ofSeconds(20))
                .maxRetries(1)
                .build();
    }

    @Override
    public boolean isConfigurado() {
        return client != null;
    }

    @Override
    public RespostaIa gerar(String promptSistema, List<ChatMensagemDto> mensagens) {
        if (!isConfigurado()) {
            throw new ChatIndisponivelException("Chave da API de IA não configurada");
        }

        var params = MessageCreateParams.builder()
                .model(modelo)
                .maxTokens(MAX_TOKENS)
                .system(promptSistema)
                .outputConfig(StructuredOutputConfig.<RespostaIa>builder()
                        .format(RespostaIa.class)
                        .effort(OutputConfig.Effort.LOW)
                        .build());

        for (var mensagem : mensagens) {
            if (mensagem.getPapel() == ChatPapelEnum.USUARIO) {
                params.addUserMessage(mensagem.getConteudo());
            } else {
                params.addAssistantMessage(mensagem.getConteudo());
            }
        }

        try {
            var response = client.messages().create(params.build());
            var stop = response.stopReason().orElse(null);
            log.info("Chat IA: stop={}, tokensEntrada={}, tokensSaida={}",
                    stop, response.usage().inputTokens(), response.usage().outputTokens());

            // Recusa, corte por limite ou schema inválido: o conteúdo não é utilizável
            if (!StopReason.END_TURN.equals(stop)) {
                throw new ChatIndisponivelException("Resposta da IA não utilizável: " + stop);
            }
            return response.content().stream()
                    .flatMap(bloco -> bloco.text().stream())
                    .reduce((anterior, ultimo) -> ultimo)
                    .orElseThrow(() -> new ChatIndisponivelException("Resposta da IA sem texto"))
                    .text();
        } catch (AnthropicServiceException e) {
            throw new ChatIndisponivelException("API de IA respondeu com status " + e.statusCode(), e);
        } catch (AnthropicException e) {
            throw new ChatIndisponivelException("Falha ao chamar a API de IA: " + e.getClass().getSimpleName(), e);
        }
    }

    @PreDestroy
    void fechar() {
        if (client != null) {
            client.close();
        }
    }
}
