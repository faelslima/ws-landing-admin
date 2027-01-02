package br.eti.logos.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class CancelarComDevolucaoRequestDto {

    @NotBlank
    private String motivo;

    /** O valor que o admin viu na tela: se o cálculo mudou (virada do dia), a operação é recusada. */
    @NotNull
    @Positive
    private BigDecimal valor;

    /** O dinheiro já foi devolvido fora do sistema (Pix ou app do PagBank). */
    private boolean devolvidoPorFora;
}
