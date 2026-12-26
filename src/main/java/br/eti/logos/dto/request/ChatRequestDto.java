package br.eti.logos.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChatRequestDto implements Serializable {

    /** Histórico em ordem cronológica; a última mensagem é a pergunta atual do visitante. */
    @NotEmpty
    @Size(max = 20)
    private List<@NotNull @Valid ChatMensagemDto> mensagens;

    /** Idioma da interface: pt, en ou es. */
    private String lang;
}
