package com.krikbuzz.krikbuzz_live.chat;

import java.util.List;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/matches/{matchId}")
public class ChatController {

    private final ChatService chatService;

    public ChatController(ChatService chatService) {
        this.chatService = chatService;
    }

    @PostMapping("/chat")
    public ChatMessage post(@PathVariable String matchId, Authentication authentication,
                            @RequestBody ChatService.ChatRequest request) {
        return chatService.post(authentication.getName(), matchId, request);
    }

    @GetMapping("/messages")
    public List<ChatMessage> recent(@PathVariable String matchId) {
        return chatService.recent(matchId);
    }
}
