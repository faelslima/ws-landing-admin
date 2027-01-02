package br.eti.logos.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.UUID;

/** Quanto devolver se a igreja cancelar hoje. {@code pagamentoId} nulo = não há o que devolver. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DevolucaoCancelamentoDto {
    private UUID pagamentoId;
    private BigDecimal valor;
    private boolean arrependimento;     // até 7 dias do pagamento: valor integral
    private boolean automatica;         // false = o PagBank não estorna parte do valor: devolver por fora
    private long diasRestantes;
    private String acessoAte;           // ISO 8601, se cancelar só a renovação
}
