package br.eti.logos.core.exception;

public class ChatIndisponivelException extends RuntimeException {

    public ChatIndisponivelException(String message) {
        super(message);
    }

    public ChatIndisponivelException(String message, Throwable cause) {
        super(message, cause);
    }
}
