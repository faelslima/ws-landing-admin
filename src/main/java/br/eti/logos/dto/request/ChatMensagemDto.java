package br.eti.logos.dto.request;

import br.eti.logos.enums.ChatPapelEnum;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChatMensagemDto implements Serializable {

    @NotNull
    private ChatPapelEnum papel;

    @NotBlank
    @Size(max = 2000)
    private String conteudo;
}
