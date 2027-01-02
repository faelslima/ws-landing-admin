package br.eti.logos.dto.pagbank;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** GET /invoices/{id}/payments: tentativas de cobrança de uma fatura. */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class InvoicePaymentsDto {

    private List<Payment> payments;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Payment {
        private String id;      // PAYM_XXXXXXXX-...
        private String status;  // PENDING, APPROVED, DENIED, UNPAID, REFUNDED, IN_ANALYSIS
    }
}
