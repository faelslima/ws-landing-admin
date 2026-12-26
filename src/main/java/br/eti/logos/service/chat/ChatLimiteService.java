package br.eti.logos.service.chat;

public interface ChatLimiteService {

    /** Consome uma mensagem da cota do IP e da cota diária global. */
    void consumir(String ip);
}
