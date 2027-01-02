package br.eti.logos.dto.request;

import jakarta.validation.constraints.Size;
import lombok.Data;

import java.io.Serializable;

@Data
public class NotaFiscalRequestDto implements Serializable {

    /** Vazio desfaz a marcação. */
    @Size(max = 60, message = "O número da nota deve ter até 60 caracteres")
    private String numero;
}
