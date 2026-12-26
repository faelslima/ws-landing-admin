package br.eti.logos.service.chat.impl;

import br.eti.logos.core.exception.ChatIndisponivelException;
import br.eti.logos.dto.request.ChatMensagemDto;
import br.eti.logos.dto.request.ChatRequestDto;
import br.eti.logos.dto.response.ChatResponseDto;
import br.eti.logos.dto.response.PlanoResponseDto;
import br.eti.logos.enums.ChatAcaoEnum;
import br.eti.logos.enums.ChatPapelEnum;
import br.eti.logos.enums.PlanoTierEnum;
import br.eti.logos.service.chat.ChatIaClient;
import br.eti.logos.service.chat.ChatLimiteService;
import br.eti.logos.service.chat.ChatService;
import br.eti.logos.service.plano.PlanoService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

@Service
public class ChatServiceImpl implements ChatService {

    private static final BigDecimal MESES_NO_ANO = BigDecimal.valueOf(12);

    /** Mesmo corte usado pela landing para exibir "usuários ilimitados". */
    private static final int LIMITE_ILIMITADO = 999_999;

    private final ChatLimiteService limiteService;
    private final ChatIaClient iaClient;
    private final PlanoService planoService;
    private final String promptBase;

    public ChatServiceImpl(
            ChatLimiteService limiteService,
            ChatIaClient iaClient,
            PlanoService planoService,
            @Value("classpath:prompts/chat-landing.md") Resource prompt) throws IOException {
        this.limiteService = limiteService;
        this.iaClient = iaClient;
        this.planoService = planoService;
        this.promptBase = prompt.getContentAsString(StandardCharsets.UTF_8);
    }

    @Override
    public ChatResponseDto responder(ChatRequestDto request, String ip) {
        if (!iaClient.isConfigurado()) {
            throw new ChatIndisponivelException("Chave da API de IA não configurada");
        }
        var conversa = normalizarConversa(request.getMensagens());
        limiteService.consumir(ip);

        // Ordem estável: o código P1..Pn enviado à IA é a posição nesta lista
        var planos = planoService.listarPlanosAtivos().stream()
                .sorted(Comparator.comparing(PlanoResponseDto::getTier)
                        .thenComparing(PlanoResponseDto::getId))
                .toList();

        var resposta = iaClient.gerar(montarPrompt(planos, request.getLang()), conversa);
        if (resposta.resposta() == null || resposta.resposta().isBlank()) {
            throw new ChatIndisponivelException("Resposta da IA vazia");
        }
        return aplicarAcao(resposta, planos);
    }

    /** A API exige que a conversa comece e termine com o visitante. */
    private List<ChatMensagemDto> normalizarConversa(List<ChatMensagemDto> mensagens) {
        if (mensagens.getLast().getPapel() != ChatPapelEnum.USUARIO) {
            throw new IllegalArgumentException("A última mensagem deve ser do visitante");
        }
        return mensagens.stream()
                .dropWhile(m -> m.getPapel() != ChatPapelEnum.USUARIO)
                .toList();
    }

    /** A IA apenas sugere; só chega ao checkout um plano que realmente pode ser assinado. */
    private ChatResponseDto aplicarAcao(ChatIaClient.RespostaIa ia, List<PlanoResponseDto> planos) {
        var acao = ia.acao() != null ? ia.acao() : ChatAcaoEnum.NENHUMA;
        var response = ChatResponseDto.builder().resposta(ia.resposta().strip()).acao(acao);

        if (acao == ChatAcaoEnum.ASSINAR) {
            var plano = buscarPorCodigo(ia.planoCodigo(), planos);
            if (plano == null) {
                response.acao(ChatAcaoEnum.VER_PLANOS);
            } else if (plano.getTier() == PlanoTierEnum.ENTERPRISE) {
                response.acao(ChatAcaoEnum.FALAR_COM_EQUIPE);
            } else if (!isAssinavel(plano)) {
                response.acao(ChatAcaoEnum.VER_PLANOS);
            } else {
                response.planoId(plano.getId());
            }
        }
        return response.build();
    }

    private PlanoResponseDto buscarPorCodigo(String codigo, List<PlanoResponseDto> planos) {
        for (int i = 0; i < planos.size(); i++) {
            if (codigoPlano(i).equalsIgnoreCase(codigo)) {
                return planos.get(i);
            }
        }
        return null;
    }

    private boolean isAssinavel(PlanoResponseDto plano) {
        return plano.getTier() != PlanoTierEnum.ENTERPRISE && plano.getPagbankPlanId() != null;
    }

    private String codigoPlano(int indice) {
        return "P" + (indice + 1);
    }

    private String montarPrompt(List<PlanoResponseDto> planos, String lang) {
        var prompt = new StringBuilder(promptBase.strip()).append("\n\n## Planos disponíveis hoje\n");
        if (planos.isEmpty()) {
            prompt.append("Nenhum plano carregado. Não informe preços; ofereça FALAR_COM_EQUIPE.\n");
        }
        for (int i = 0; i < planos.size(); i++) {
            prompt.append(descreverPlano(codigoPlano(i), planos.get(i)));
        }
        return prompt.append("\nIdioma da interface do visitante: ").append(nomeIdioma(lang)).append('.').toString();
    }

    private String descreverPlano(String codigo, PlanoResponseDto plano) {
        var enterprise = plano.getTier() == PlanoTierEnum.ENTERPRISE;
        var texto = new StringBuilder("- ").append("[código ").append(codigo).append("] ").append(plano.getNome())
                .append(" (nível ").append(plano.getTier()).append(")");
        if (plano.getDescricao() != null) {
            texto.append(": ").append(plano.getDescricao());
        }
        if (enterprise) {
            texto.append(". Preço sob consulta, somente com a equipe");
        } else {
            var moeda = NumberFormat.getCurrencyInstance(Locale.of("pt", "BR"));
            texto.append(". ").append(moeda.format(plano.getValorAnual())).append(" por ano (equivale a ")
                    .append(moeda.format(plano.getValorAnual().divide(MESES_NO_ANO, 2, RoundingMode.HALF_UP)))
                    .append(" por mês)");
            if (!isAssinavel(plano)) {
                texto.append(". INDISPONÍVEL para assinatura no momento");
            }
        }
        texto.append(descreverLimite(plano.getLimiteUsuarios()));
        if (plano.getRecursos() != null && !plano.getRecursos().isEmpty()) {
            texto.append(". Inclui: ").append(String.join("; ", plano.getRecursos()));
        }
        return texto.append(".\n").toString();
    }

    private String descreverLimite(Integer limite) {
        if (limite == null) return "";
        return limite >= LIMITE_ILIMITADO ? ". Usuários ilimitados" : ". Até " + limite + " usuários";
    }

    private String nomeIdioma(String lang) {
        if (lang != null && lang.startsWith("en")) return "inglês";
        if (lang != null && lang.startsWith("es")) return "espanhol";
        return "português do Brasil";
    }
}
