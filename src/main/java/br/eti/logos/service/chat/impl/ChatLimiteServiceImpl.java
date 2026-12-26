package br.eti.logos.service.chat.impl;

import br.eti.logos.core.exception.ChatIndisponivelException;
import br.eti.logos.core.exception.LimiteChatExcedidoException;
import br.eti.logos.service.chat.ChatLimiteService;
import org.apache.commons.codec.digest.DigestUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

@Service
public class ChatLimiteServiceImpl implements ChatLimiteService {

    /** INCR + EXPIRE atômicos: um contador nunca fica sem expiração. */
    private static final RedisScript<Long> INCREMENTAR = new DefaultRedisScript<>("""
            local total = redis.call('INCR', KEYS[1])
            if total == 1 then redis.call('EXPIRE', KEYS[1], ARGV[1]) end
            return total
            """, Long.class);

    private final StringRedisTemplate redis;
    private final String prefixo;
    private final int maxPorIp;
    private final Duration janelaIp;
    private final int maxDiario;

    public ChatLimiteServiceImpl(
            StringRedisTemplate redis,
            @Value("${app.env}") String ambiente,
            @Value("${chat.limite.por-ip:20}") int maxPorIp,
            @Value("${chat.limite.janela-ip:10m}") Duration janelaIp,
            @Value("${chat.limite.diario:2000}") int maxDiario) {
        this.redis = redis;
        this.prefixo = ambiente + ":landing:chat:";
        this.maxPorIp = maxPorIp;
        this.janelaIp = janelaIp;
        this.maxDiario = maxDiario;
    }

    @Override
    public void consumir(String ip) {
        // IP primeiro: quem já foi bloqueado não consome a cota diária dos demais
        if (incrementar("ip:" + DigestUtils.sha256Hex(ip), janelaIp) > maxPorIp) {
            throw new LimiteChatExcedidoException("Limite de mensagens por IP atingido");
        }
        if (incrementar("dia:" + LocalDate.now(ZoneOffset.UTC), Duration.ofDays(1)) > maxDiario) {
            throw new ChatIndisponivelException("Limite diário global do chat atingido");
        }
    }

    private long incrementar(String sufixo, Duration ttl) {
        try {
            var total = redis.execute(INCREMENTAR, List.of(prefixo + sufixo), String.valueOf(ttl.toSeconds()));
            if (total == null) {
                throw new ChatIndisponivelException("Contador de limite do chat sem resposta");
            }
            return total;
        } catch (DataAccessException e) {
            // Sem contador não há controle de custo: melhor ficar indisponível
            throw new ChatIndisponivelException("Redis indisponível para o limite do chat", e);
        }
    }
}
