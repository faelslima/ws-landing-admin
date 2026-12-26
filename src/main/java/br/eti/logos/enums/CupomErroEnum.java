package br.eti.logos.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/** O nome da constante vai na resposta como "codigo": o frontend traduz por ele. */
@Getter
@RequiredArgsConstructor
public enum CupomErroEnum {
    NAO_ENCONTRADO(HttpStatus.UNPROCESSABLE_ENTITY, "Cupom não encontrado."),
    INATIVO(HttpStatus.UNPROCESSABLE_ENTITY, "Este cupom não está mais ativo."),
    EXPIRADO(HttpStatus.UNPROCESSABLE_ENTITY, "Este cupom expirou."),
    LIMITE_ATINGIDO(HttpStatus.UNPROCESSABLE_ENTITY, "Este cupom já atingiu o limite de usos."),
    RECUSADO(HttpStatus.UNPROCESSABLE_ENTITY, "Este cupom não pode ser usado nesta assinatura."),
    MUITAS_TENTATIVAS(HttpStatus.TOO_MANY_REQUESTS, "Muitas tentativas. Aguarde alguns minutos.");

    private final HttpStatus status;
    private final String mensagem;
}
