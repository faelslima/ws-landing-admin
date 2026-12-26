package br.eti.logos.service.chat;

import br.eti.logos.dto.request.ChatRequestDto;
import br.eti.logos.dto.response.ChatResponseDto;

public interface ChatService {

    ChatResponseDto responder(ChatRequestDto request, String ip);
}
