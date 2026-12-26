package br.eti.logos.dto.response;

import br.eti.logos.enums.ChatAcaoEnum;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChatResponseDto implements Serializable {

    private String resposta;
    private ChatAcaoEnum acao;

    /** Preenchido apenas quando acao = ASSINAR. */
    private UUID planoId;
}
