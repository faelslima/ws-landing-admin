package br.eti.logos.dto.response;

/**
 * Resultado da cobrança inicial, para o site mostrar a situação real ao cliente.
 *
 * @param retryToken link de nova tentativa, só quando o cartão foi recusado
 */
public record CheckoutResultadoDto(Status status, String retryToken) {

    public enum Status { APROVADO, PROCESSANDO, RECUSADO }
}
