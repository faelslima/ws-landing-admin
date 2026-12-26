package br.eti.logos.controller.publico;

import br.eti.logos.core.util.ClientIpUtil;
import br.eti.logos.dto.request.ChatRequestDto;
import br.eti.logos.dto.response.ChatResponseDto;
import br.eti.logos.service.chat.ChatService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/public/chat")
@RequiredArgsConstructor
public class PublicChatApi {

    private final ChatService chatService;

    @PostMapping
    public ResponseEntity<ChatResponseDto> responder(
            @RequestBody @Valid ChatRequestDto request, HttpServletRequest httpRequest) {
        return ResponseEntity.ok(chatService.responder(request, ClientIpUtil.resolver(httpRequest)));
    }
}
