package com.example.config;

import com.example.module.classroom.websocket.ClassroomWebSocketHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

/**
 * WebSocket 配置
 *
 * <p>虚拟课堂通道 {@code /ws/classroom}；握手时通过查询参数 {@code token} 完成认证 （浏览器 WebSocket API 无法自定义
 * Authorization 头），因此该路径在 Security 中放行， 由 {@link ClassroomWebSocketHandler} 自行校验 JWT 与会话访问权。
 */
@Configuration
@EnableWebSocket
@RequiredArgsConstructor
public class WebSocketConfig implements WebSocketConfigurer {

    private final ClassroomWebSocketHandler classroomWebSocketHandler;

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(classroomWebSocketHandler, "/ws/classroom")
                .setAllowedOriginPatterns("*");
    }
}
