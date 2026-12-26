package br.eti.logos.core.exception;

import br.eti.logos.enums.CupomErroEnum;
import lombok.Getter;

@Getter
public class CupomInvalidoException extends RuntimeException {

    private final CupomErroEnum erro;

    public CupomInvalidoException(CupomErroEnum erro) {
        super(erro.getMensagem());
        this.erro = erro;
    }
}
