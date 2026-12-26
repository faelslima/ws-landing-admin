package br.eti.logos.core.util;

import jakarta.servlet.http.HttpServletRequest;
import lombok.experimental.UtilityClass;

import java.net.InetAddress;
import java.net.UnknownHostException;

@UtilityClass
public class ClientIpUtil {

    /**
     * Só confia no X-Forwarded-For quando a conexão vem de um proxy da rede interna, e usa
     * o último valor: é o que o proxy acrescentou — os anteriores o cliente pode forjar.
     */
    public String resolver(HttpServletRequest request) {
        var remoto = request.getRemoteAddr();
        var encaminhado = request.getHeader("X-Forwarded-For");
        if (encaminhado == null || encaminhado.isBlank() || !isRedeInterna(remoto)) {
            return remoto;
        }
        var ultimo = encaminhado.substring(encaminhado.lastIndexOf(',') + 1).strip();
        return ultimo.isEmpty() ? remoto : ultimo;
    }

    private boolean isRedeInterna(String ip) {
        try {
            var endereco = InetAddress.getByName(ip);
            return endereco.isLoopbackAddress() || endereco.isSiteLocalAddress();
        } catch (UnknownHostException e) {
            return false;
        }
    }
}
