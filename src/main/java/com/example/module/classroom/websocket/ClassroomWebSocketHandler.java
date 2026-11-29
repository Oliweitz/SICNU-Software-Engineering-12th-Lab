package com.example.module.classroom.websocket;

import com.example.module.classroom.dto.ClassroomEventVO;
import com.example.module.classroom.dto.ClassroomScriptEvent;
import com.example.module.classroom.entity.ClassroomSession;
import com.example.module.classroom.service.ClassroomService;
import com.example.module.user.service.RbacService;
import com.example.security.JwtUtil;
import com.example.security.LoginUser;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * 虚拟课堂 WebSocket 处理器
 *
 * <p>浏览器建立连接：{@code ws://host/ws/classroom?sessionId=1&token=<JWT>}。 握手后校验 JWT
 * 与会话访问权，然后按脚本间隔回放虚拟学生行为事件；每条事件会写入 {@code student_behavior_event}，前端按 studentNo 更新座位状态。 教师可发送
 * {@code {"type":"TEACHER_MESSAGE","content":"..."}}，广播给同一会话的所有连接。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ClassroomWebSocketHandler extends TextWebSocketHandler {

    private static final DateTimeFormatter DATE_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final ClassroomService classroomService;

    private final JwtUtil jwtUtil;

    private final RbacService rbacService;

    private final ObjectMapper objectMapper;

    private final Map<Long, Set<WebSocketSession>> rooms = new ConcurrentHashMap<>();

    /** 已启动脚本的会话，避免同一会话多个连接重复回放 */
    private final Set<Long> scheduledSessions = ConcurrentHashMap.newKeySet();

    private final ScheduledExecutorService scheduler =
            Executors.newScheduledThreadPool(
                    2,
                    runnable -> {
                        Thread thread = new Thread(runnable, "classroom-ws");
                        thread.setDaemon(true);
                        return thread;
                    });

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        try {
            Long sessionId = queryLong(session, "sessionId");
            String token = query(session, "token");
            if (sessionId == null || token == null) {
                close(session, "缺少 sessionId 或 token");
                return;
            }
            LoginUser user = jwtUtil.parseToken(token);
            user.setRoles(
                    rbacService.listRoles(user.getId()).stream()
                            .map(Enum::name)
                            .collect(Collectors.toList()));
            ClassroomSession classroom = classroomService.sessionForWebSocket(sessionId, user);

            session.getAttributes().put("sessionId", sessionId);
            rooms.computeIfAbsent(sessionId, key -> ConcurrentHashMap.newKeySet()).add(session);

            Map<String, Object> connected = new LinkedHashMap<>();
            connected.put("type", "CONNECTED");
            connected.put("sessionId", sessionId);
            connected.put("studentCount", classroom.getStudentCount());
            connected.put("mode", classroom.getMode());
            send(session, connected);

            // 断线重连时补发已落库事件，再继续实时流
            for (ClassroomEventVO event : classroomService.events(sessionId, user)) {
                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("type", "EVENT");
                payload.put("sessionId", sessionId);
                payload.put("studentNo", event.getStudentNo());
                payload.put("behavior", event.getBehavior());
                payload.put("occurredAt", event.getOccurredAt());
                payload.put("payload", event.getPayload());
                send(session, payload);
            }

            scheduleScript(classroom);
        } catch (Exception e) {
            log.warn("虚拟课堂 WebSocket 握手失败: {}", e.getMessage());
            close(session, "认证失败或无权限");
        }
    }

    private void scheduleScript(ClassroomSession classroom) {
        Long sessionId = classroom.getId();
        if (!scheduledSessions.add(sessionId)) {
            return;
        }
        try {
            List<ClassroomScriptEvent> script =
                    objectMapper.readValue(
                            classroom.getScriptJson(),
                            new TypeReference<List<ClassroomScriptEvent>>() {});
            long delay = 0;
            for (ClassroomScriptEvent event : script) {
                delay += Math.max(300, event.getDelayMs());
                scheduler.schedule(() -> emit(sessionId, event), delay, TimeUnit.MILLISECONDS);
            }
            long finishDelay = delay + 800;
            scheduler.schedule(
                    () -> {
                        Map<String, Object> end = new LinkedHashMap<>();
                        end.put("type", "CLASSROOM_END");
                        end.put("sessionId", sessionId);
                        end.put("occurredAt", LocalDateTime.now().format(DATE_TIME));
                        broadcast(sessionId, end);
                        classroomService.finish(sessionId);
                        rooms.remove(sessionId);
                        scheduledSessions.remove(sessionId);
                    },
                    finishDelay,
                    TimeUnit.MILLISECONDS);
        } catch (Exception e) {
            log.warn("虚拟课堂脚本解析失败: sessionId={}", sessionId, e);
            closeRoom(sessionId, "课堂脚本解析失败");
        }
    }

    private void emit(Long sessionId, ClassroomScriptEvent event) {
        if (!classroomService.isActive(sessionId)) {
            return;
        }
        try {
            classroomService.recordEvent(
                    sessionId,
                    event.getStudentNo(),
                    event.getBehavior(),
                    event.getPayload() == null
                            ? null
                            : objectMapper.writeValueAsString(event.getPayload()));
            Map<String, Object> message = new LinkedHashMap<>();
            message.put("type", "EVENT");
            message.put("sessionId", sessionId);
            message.put("studentNo", event.getStudentNo());
            message.put("behavior", event.getBehavior());
            message.put("occurredAt", LocalDateTime.now().format(DATE_TIME));
            message.put("payload", event.getPayload());
            broadcast(sessionId, message);
        } catch (Exception e) {
            log.warn("虚拟课堂事件推送失败: sessionId={}", sessionId, e);
        }
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        Long sessionId = (Long) session.getAttributes().get("sessionId");
        if (sessionId == null) {
            return;
        }
        try {
            JsonNode node = objectMapper.readTree(message.getPayload());
            if ("TEACHER_MESSAGE".equals(node.path("type").asText())) {
                String content = node.path("content").asText("");
                if (content.isBlank()) {
                    return;
                }
                Map<String, Object> reply = new LinkedHashMap<>();
                reply.put("type", "TEACHER_MESSAGE");
                reply.put("sessionId", sessionId);
                reply.put("content", content);
                reply.put("occurredAt", LocalDateTime.now().format(DATE_TIME));
                broadcast(sessionId, reply);
            }
        } catch (Exception e) {
            log.debug("忽略无法解析的 WebSocket 消息: {}", message.getPayload());
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        Long sessionId = (Long) session.getAttributes().get("sessionId");
        if (sessionId != null) {
            Set<WebSocketSession> room = rooms.get(sessionId);
            if (room != null) {
                room.remove(session);
                if (room.isEmpty()) {
                    rooms.remove(sessionId);
                }
            }
        }
    }

    private void broadcast(Long sessionId, Map<String, Object> payload) {
        Set<WebSocketSession> room = rooms.get(sessionId);
        if (room == null) {
            return;
        }
        String json;
        try {
            json = objectMapper.writeValueAsString(payload);
        } catch (Exception e) {
            return;
        }
        room.forEach(session -> sendText(session, json));
    }

    private void send(WebSocketSession session, Map<String, Object> payload) {
        try {
            sendText(session, objectMapper.writeValueAsString(payload));
        } catch (Exception e) {
            log.debug("WebSocket 发送失败: {}", e.getMessage());
        }
    }

    private void sendText(WebSocketSession session, String text) {
        synchronized (session) {
            try {
                if (session.isOpen()) {
                    session.sendMessage(new TextMessage(text));
                }
            } catch (Exception e) {
                log.debug("WebSocket 写入失败: {}", e.getMessage());
            }
        }
    }

    private void closeRoom(Long sessionId, String reason) {
        Set<WebSocketSession> room = rooms.get(sessionId);
        if (room != null) {
            room.forEach(session -> close(session, reason));
            rooms.remove(sessionId);
        }
    }

    private void close(WebSocketSession session, String reason) {
        try {
            session.close(CloseStatus.POLICY_VIOLATION.withReason(reason));
        } catch (Exception ignored) {
            // 连接可能已关闭
        }
    }

    private String query(WebSocketSession session, String name) {
        if (session.getUri() == null) {
            return null;
        }
        return UriComponentsBuilder.fromUri(session.getUri())
                .build()
                .getQueryParams()
                .getFirst(name);
    }

    private Long queryLong(WebSocketSession session, String name) {
        String value = query(session, name);
        if (value == null) {
            return null;
        }
        try {
            return Long.valueOf(value);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @jakarta.annotation.PreDestroy
    public void shutdown() {
        scheduler.shutdownNow();
    }
}
