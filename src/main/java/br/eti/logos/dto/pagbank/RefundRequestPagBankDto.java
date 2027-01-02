package br.eti.logos.dto.pagbank;

/** Corpo de POST /payments/{id}/refunds, em centavos. */
public record RefundRequestPagBankDto(Amount amount) {

    public record Amount(Integer value, String currency) { }

    public static RefundRequestPagBankDto de(Integer centavos) {
        return new RefundRequestPagBankDto(new Amount(centavos, "BRL"));
    }
}
