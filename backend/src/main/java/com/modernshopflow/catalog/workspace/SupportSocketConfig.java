package com.modernshopflow.catalog.workspace;

import java.util.Arrays;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.server.HandshakeInterceptor;

@Configuration
@EnableWebSocket
public class SupportSocketConfig implements WebSocketConfigurer {
    private final SupportSocketHandler handler;
    private final String[] origins;

    public SupportSocketConfig(SupportSocketHandler handler,
            @Value("${app.cors.allowed-origins:http://localhost:5173}") String origins) {
        this.handler = handler;
        this.origins = Arrays.stream(origins.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toArray(String[]::new);
    }

    @Override public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(handler, "/ws/support").addInterceptors(new HandshakeInterceptor() {
            @Override public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                    WebSocketHandler ignored, Map<String, Object> attributes) {
                if (!(request instanceof ServletServerHttpRequest servlet)) return false;
                var session = servlet.getServletRequest().getSession(false);
                if (session != null && session.getAttribute("userId") != null && request.getPrincipal() != null) {
                    attributes.put("httpSession", session);
                    return true;
                }
                // Direct connections authenticate in the first WebSocket frame, never in the URL.
                // Spring's allowed-origins interceptor still validates this browser origin.
                return servlet.getServletRequest().getHeader("Origin") != null;
            }
            @Override public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                    WebSocketHandler ignored, Exception exception) {}
        }).setAllowedOrigins(origins);
    }
}
