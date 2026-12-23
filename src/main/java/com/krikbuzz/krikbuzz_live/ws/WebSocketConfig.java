package com.krikbuzz.krikbuzz_live.ws;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

@Configuration
@EnableWebSocket
public class WebSocketConfig implements WebSocketConfigurer {

    private final LiveMatchWsHandler liveMatchWsHandler;

    public WebSocketConfig(LiveMatchWsHandler liveMatchWsHandler) {
        this.liveMatchWsHandler = liveMatchWsHandler;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        // Public live feed: match reads are unauthenticated (plan API contract).
        registry.addHandler(liveMatchWsHandler, "/ws")
                .setAllowedOriginPatterns("*");
    }
}
