package br.eti.logos.service.chat.impl;

import br.eti.logos.core.exception.ChatIndisponivelException;
import br.eti.logos.core.exception.LimiteChatExcedidoException;
import br.eti.logos.dto.request.ChatMensagemDto;
import br.eti.logos.dto.request.ChatRequestDto;
import br.eti.logos.dto.response.PlanoResponseDto;
import br.eti.logos.enums.ChatAcaoEnum;
import br.eti.logos.enums.ChatPapelEnum;
import br.eti.logos.enums.PlanoTierEnum;
import br.eti.logos.service.chat.ChatIaClient;
import br.eti.logos.service.chat.ChatIaClient.RespostaIa;
import br.eti.logos.service.chat.ChatLimiteService;
import br.eti.logos.service.plano.PlanoService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.ClassPathResource;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class ChatServiceImplTest {

    private final ChatLimiteService limite = mock(ChatLimiteService.class);
    private final ChatIaClient ia = mock(ChatIaClient.class);
    private final PlanoService planos = mock(PlanoService.class);
    private final PlanoResponseDto starter = plano("Starter", PlanoTierEnum.STARTER, "1200.00", "PLAN_1");
    private final PlanoResponseDto growth = plano("Growth", PlanoTierEnum.GROWTH, "3600.00", null);
    private final PlanoResponseDto enterprise = plano("Enterprise", PlanoTierEnum.ENTERPRISE, "0", null);
    private ChatServiceImpl service;

    @BeforeEach
    void setUp() throws Exception {
        when(ia.isConfigurado()).thenReturn(true);
        when(planos.listarPlanosAtivos()).thenReturn(List.of(enterprise, growth, starter));
        service = new ChatServiceImpl(limite, ia, planos, new ClassPathResource("prompts/chat-landing.md"));
    }

    @Test
    void assinarDevolveOPlanoCorrespondenteAoCodigo() {
        responderCom(ChatAcaoEnum.ASSINAR, "P1");
        var r = service.responder(pergunta("quero o starter"), "1.1.1.1");
        assertThat(r.getAcao()).isEqualTo(ChatAcaoEnum.ASSINAR);
        assertThat(r.getPlanoId()).isEqualTo(starter.getId());
    }

    @Test
    void planoNaoAssinavelNuncaViraAssinar() {
        responderCom(ChatAcaoEnum.ASSINAR, "P2");
        assertThat(service.responder(pergunta("x"), "ip").getAcao()).isEqualTo(ChatAcaoEnum.VER_PLANOS);
        responderCom(ChatAcaoEnum.ASSINAR, "P9");
        assertThat(service.responder(pergunta("x"), "ip").getAcao()).isEqualTo(ChatAcaoEnum.VER_PLANOS);
        responderCom(ChatAcaoEnum.ASSINAR, "P3");
        var r = service.responder(pergunta("x"), "ip");
        assertThat(r.getAcao()).isEqualTo(ChatAcaoEnum.FALAR_COM_EQUIPE);
        assertThat(r.getPlanoId()).isNull();
    }

    @Test
    void promptUsaPrecosDoBancoEIdioma() {
        responderCom(ChatAcaoEnum.NENHUMA, "");
        var request = pergunta("how much?");
        request.setLang("en");
        service.responder(request, "ip");

        var prompt = ArgumentCaptor.forClass(String.class);
        verify(ia).gerar(prompt.capture(), any());
        assertThat(prompt.getValue().replace('\u00a0', ' '))
                .contains("[código P1] Starter (nível STARTER)", "R$ 1.200,00 por ano", "R$ 100,00 por mês")
                .contains("[código P2] Growth (nível GROWTH)", "INDISPONÍVEL")
                .contains("Preço sob consulta, somente com a equipe. Até 50 usuários")
                .doesNotContain("ilimitados")
                .endsWith("inglês.");
    }

    @Test
    void descartaSaudacaoInicialDoAssistente() {
        responderCom(ChatAcaoEnum.NENHUMA, "");
        var usuario = new ChatMensagemDto(ChatPapelEnum.USUARIO, "oi");
        service.responder(ChatRequestDto.builder().mensagens(List.of(
                new ChatMensagemDto(ChatPapelEnum.ASSISTENTE, "Olá!"), usuario)).build(), "ip");
        verify(ia).gerar(anyString(), eq(List.of(usuario)));
    }

    @Test
    void conversaTerminadaPeloAssistenteEhRejeitadaSemGastarCota() {
        var request = ChatRequestDto.builder().mensagens(List.of(
                new ChatMensagemDto(ChatPapelEnum.ASSISTENTE, "Olá!"))).build();
        assertThatThrownBy(() -> service.responder(request, "ip")).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(limite);
    }

    @Test
    void limiteExcedidoNaoChamaAIa() {
        doThrow(new LimiteChatExcedidoException("x")).when(limite).consumir("ip");
        assertThatThrownBy(() -> service.responder(pergunta("x"), "ip"))
                .isInstanceOf(LimiteChatExcedidoException.class);
        verify(ia, never()).gerar(any(), any());
    }

    @Test
    void semChaveFicaIndisponivel() {
        when(ia.isConfigurado()).thenReturn(false);
        assertThatThrownBy(() -> service.responder(pergunta("x"), "ip"))
                .isInstanceOf(ChatIndisponivelException.class);
    }

    private void responderCom(ChatAcaoEnum acao, String codigo) {
        when(ia.gerar(anyString(), any())).thenReturn(new RespostaIa("ok", acao, codigo));
    }

    private ChatRequestDto pergunta(String texto) {
        return ChatRequestDto.builder()
                .mensagens(List.of(new ChatMensagemDto(ChatPapelEnum.USUARIO, texto))).build();
    }

    private static PlanoResponseDto plano(String nome, PlanoTierEnum tier, String valor, String pagbankId) {
        return PlanoResponseDto.builder().id(UUID.randomUUID()).nome(nome).tier(tier).limiteUsuarios(50)
                .valorAnual(new BigDecimal(valor)).pagbankPlanId(pagbankId).recursos(List.of("Membros")).build();
    }
}
