package com.xianguoji.server.common.websocket;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

@Configuration
@EnableWebSocket
@RequiredArgsConstructor
public class WebSocketConfig implements WebSocketConfigurer {

    private final AdminWebSocketHandler adminWebSocketHandler;
    private final WebSocketAuthInterceptor webSocketAuthInterceptor;

    @org.springframework.beans.factory.annotation.Value("${xianguoji.security.cors.allowed-origins:}")
    private String origins;

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(adminWebSocketHandler, "/ws/admin")
                .addInterceptors(webSocketAuthInterceptor)
                .setAllowedOrigins(com.xianguoji.server.common.config.WebMvcConfig.trustedOrigins(origins));
    }
}
