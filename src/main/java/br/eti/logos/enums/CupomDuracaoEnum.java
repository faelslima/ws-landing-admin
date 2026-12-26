package br.eti.logos.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.Arrays;

/** Em quantas anuidades o desconto se aplica. */
@Getter
@RequiredArgsConstructor
public enum CupomDuracaoEnum {
    PRIMEIRA_FATURA("ONCE"),
    REPETIR("REPEATING"),
    SEMPRE("FOREVER");

    private final String pagbank;

    public static CupomDuracaoEnum dePagbank(String valor) {
        return Arrays.stream(values()).filter(d -> d.pagbank.equals(valor)).findFirst()
                .orElseThrow(() -> new IllegalStateException("Duração de cupom desconhecida no PagBank: " + valor));
    }
}
