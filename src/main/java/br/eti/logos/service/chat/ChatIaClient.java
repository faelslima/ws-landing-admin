package br.eti.logos.service.chat;

import br.eti.logos.dto.request.ChatMensagemDto;
import br.eti.logos.enums.ChatAcaoEnum;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;

import java.util.List;

/** Fronteira com o provedor de IA — nenhuma outra classe conhece o SDK. */
public interface ChatIaClient {

    boolean isConfigurado();

    RespostaIa gerar(String promptSistema, List<ChatMensagemDto> mensagens);

    /** Também define o JSON Schema que a IA é obrigada a seguir. */
    record RespostaIa(
            @JsonPropertyDescription("Texto exibido ao visitante, sem markdown.")
            String resposta,
            @JsonPropertyDescription("Botão a oferecer junto da resposta.")
            ChatAcaoEnum acao,
            @JsonPropertyDescription("Código do plano (ex.: P1) quando acao = ASSINAR; caso contrário, texto vazio.")
            String planoCodigo) {
    }
}
