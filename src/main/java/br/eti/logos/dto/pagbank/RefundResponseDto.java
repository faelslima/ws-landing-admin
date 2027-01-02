package br.eti.logos.dto.pagbank;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** POST /payments/{id}/refunds */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class RefundResponseDto {
    private String id;      // REFU_XXXXXXXX-...
    private String status;  // SUCCESS
}
