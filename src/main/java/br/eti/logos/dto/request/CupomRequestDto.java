package br.eti.logos.dto.request;

import br.eti.logos.enums.CupomDuracaoEnum;
import br.eti.logos.enums.CupomTipoDescontoEnum;
import jakarta.validation.constraints.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CupomRequestDto {

    @NotBlank
    @Pattern(regexp = "\\s*[A-Za-z0-9_-]{3,30}\\s*", message = "use de 3 a 30 letras, números, hífen ou sublinhado")
    private String codigo;

    @NotBlank
    @Size(max = 65)
    private String nome;

    @NotNull
    private CupomTipoDescontoEnum tipo;

    /** Percentual (10.00 = 10%) ou valor em reais, conforme o tipo. */
    @NotNull
    @DecimalMin("0.01")
    @Digits(integer = 7, fraction = 2)
    private BigDecimal valor;

    @NotNull
    private CupomDuracaoEnum duracao;

    /** Número de anuidades; obrigatório quando duracao = REPETIR. */
    @Min(2)
    @Max(50)
    private Integer ciclos;

    @Min(1)
    private Integer limiteUsos;

    /** Último dia de validade (YYYY-MM-DD); vazio = sem validade. */
    private String validade;
}
