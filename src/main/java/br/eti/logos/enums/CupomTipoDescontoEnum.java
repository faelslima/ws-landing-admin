package br.eti.logos.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.Arrays;

@Getter
@RequiredArgsConstructor
public enum CupomTipoDescontoEnum {
    PERCENTUAL("PERCENT"),
    VALOR_FIXO("AMOUNT");

    private final String pagbank;

    public static CupomTipoDescontoEnum dePagbank(String valor) {
        return Arrays.stream(values()).filter(t -> t.pagbank.equals(valor)).findFirst()
                .orElseThrow(() -> new IllegalStateException("Tipo de desconto desconhecido no PagBank: " + valor));
    }
}
