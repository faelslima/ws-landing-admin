package br.eti.logos.service.cupom;

import br.eti.logos.core.exception.CupomInvalidoException;
import br.eti.logos.enums.CupomErroEnum;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.codec.digest.DigestUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;

/** Limita as consultas públicas de cupom por IP, contra adivinhação de códigos. */
@Slf4j
@Service
public class CupomLimiteService {

    private static final RedisScript<Long> INCREMENTAR = new DefaultRedisScript<>("""
            local total = redis.call('INCR', KEYS[1])
            if total == 1 then redis.call('EXPIRE', KEYS[1], ARGV[1]) end
            return total
            """, Long.class);

    private final StringRedisTemplate redis;
    private final String prefixo;
    private final int maxPorIp;
    private final Duration janela;

    public CupomLimiteService(
            StringRedisTemplate redis,
            @Value("${app.env}") String ambiente,
            @Value("${cupom.limite.por-ip:20}") int maxPorIp,
            @Value("${cupom.limite.janela-ip:10m}") Duration janela) {
        this.redis = redis;
        this.prefixo = ambiente + ":landing:cupom:ip:";
        this.maxPorIp = maxPorIp;
        this.janela = janela;
    }

    public void consumir(String ip) {
        Long total;
        try {
            total = redis.execute(INCREMENTAR, List.of(prefixo + DigestUtils.sha256Hex(ip)),
                    String.valueOf(janela.toSeconds()));
        } catch (DataAccessException e) {
            // Diferente do chat, aqui não há custo por chamada: sem Redis, a venda continua
            log.warn("Limite de cupom indisponível: {}", e.getMessage());
            return;
        }
        if (total != null && total > maxPorIp) {
            throw new CupomInvalidoException(CupomErroEnum.MUITAS_TENTATIVAS);
        }
    }
}
