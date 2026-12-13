package com.example.config;

import com.example.module.classroom.websocket.ClassroomWebSocketHandler;
import java.util.Arrays;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

/**
 * WebSocket 配置
 *
 * <p>虚拟课堂通道 {@code /ws/classroom}；握手时通过查询参数 {@code token} 完成认证 （浏览器 WebSocket API 无法自定义
 * Authorization 头），因此该路径在 Security 中放行， 由 {@link ClassroomWebSocketHandler} 自行校验 JWT 与会话访问权。
 *
 * <p>握手来源默认只放行本机开发地址（与 CORS 口径一致），生产通过 {@code app.websocket.allowed-origin-patterns}
 * 配置实际前端域名，避免任意站点发起跨站 WebSocket 连接（安全报告 3.12.4）。
 */
@Configuration
@EnableWebSocket
public class WebSocketConfig implements WebSocketConfigurer {

    private final ClassroomWebSocketHandler classroomWebSocketHandler;

    private final String[] allowedOriginPatterns;

    public WebSocketConfig(
            ClassroomWebSocketHandler classroomWebSocketHandler,
            @Value(
                            "${app.websocket.allowed-origin-patterns:http://localhost:*,"
                                    + "http://127.0.0.1:*}")
                    String allowedOriginPatterns) {
        this.classroomWebSocketHandler = classroomWebSocketHandler;
        this.allowedOriginPatterns =
                Arrays.stream(allowedOriginPatterns.split(","))
                        .map(String::trim)
                        .filter(pattern -> !pattern.isEmpty())
                        .toArray(String[]::new);
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(classroomWebSocketHandler, "/ws/classroom")
                .setAllowedOriginPatterns(allowedOriginPatterns);
    }
}
