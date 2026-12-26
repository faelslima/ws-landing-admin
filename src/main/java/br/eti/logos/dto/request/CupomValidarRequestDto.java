package br.eti.logos.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class CupomValidarRequestDto {

    @NotBlank
    @Size(max = 65)
    private String codigo;

    @NotNull
    private UUID planoId;
}
