package br.eti.logos.service.pagamento;

import br.eti.logos.entity.landing.Pagamento;
import br.eti.logos.enums.PagamentoStatusEnum;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

/**
 * Política de devolução: 100% até 7 dias do pagamento (art. 49 do CDC); depois, os dias não usados, sem tarifa.
 */
public record CalculoDevolucao(BigDecimal valor, boolean arrependimento, long diasRestantes) {

    private static final ZoneId FUSO = ZoneId.of("America/Sao_Paulo");
    private static final int DIAS_ARREPENDIMENTO = 7;

    public static CalculoDevolucao em(Pagamento pagamento, LocalDate hoje) {
        var pagoEm = dia(pagamento.getDataPagamento() != null ? pagamento.getDataPagamento() : pagamento.getCriadoEm());
        var expiracao = pagamento.getAssinatura().getLicenca().getDataExpiracao();
        var fim = expiracao != null ? dia(expiracao) : pagoEm.plusYears(1);
        var diasDoPeriodo = ChronoUnit.DAYS.between(fim.minusYears(1), fim);
        var restantes = Math.clamp(ChronoUnit.DAYS.between(hoje, fim), 0, diasDoPeriodo);

        // O dia do pagamento não conta no prazo
        var arrependimento = !hoje.isAfter(pagoEm.plusDays(DIAS_ARREPENDIMENTO));
        var bruto = arrependimento ? pagamento.getValor()
                : pagamento.getValor().multiply(BigDecimal.valueOf(restantes))
                        .divide(BigDecimal.valueOf(diasDoPeriodo), 2, RoundingMode.HALF_UP);

        var cobrado = pagamento.getStatus() == PagamentoStatusEnum.PAID
                || pagamento.getStatus() == PagamentoStatusEnum.PARTIALLY_REFUNDED;
        var valor = cobrado ? bruto.subtract(estornado(pagamento)).max(BigDecimal.ZERO) : BigDecimal.ZERO;
        return new CalculoDevolucao(valor, arrependimento, restantes);
    }

    public static LocalDate hoje() {
        return LocalDate.now(FUSO);
    }

    public static BigDecimal estornado(Pagamento pagamento) {
        return pagamento.getValorEstornado() != null ? pagamento.getValorEstornado() : BigDecimal.ZERO;
    }

    private static LocalDate dia(OffsetDateTime data) {
        return data.atZoneSameInstant(FUSO).toLocalDate();
    }
}
