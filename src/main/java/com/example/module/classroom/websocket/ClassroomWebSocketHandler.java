package com.example.module.classroom.websocket;

import com.example.common.constants.PermissionCodes;
import com.example.module.classroom.dto.ClassroomEventVO;
import com.example.module.classroom.dto.ClassroomScriptEvent;
import com.example.module.classroom.entity.ClassroomSession;
import com.example.module.classroom.event.ClassroomEndedEvent;
import com.example.module.classroom.service.ClassroomService;
import com.example.module.classroom.support.ClassroomInteractionReplies;
import com.example.module.user.dto.UserAuthorityVO;
import com.example.module.user.entity.SysUser;
import com.example.module.user.service.RbacService;
import com.example.security.JwtUtil;
import com.example.security.LoginUser;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.PingMessage;
import org.springframework.web.socket.PongMessage;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * 虚拟课堂 WebSocket 处理器
 *
 * <p>浏览器建立连接：{@code ws://host/ws/classroom?sessionId=1&token=<JWT>}。握手时与 REST 过滤器同口径校验
 * 用户存在性与令牌版本（token_version），随后按脚本间隔回放虚拟学生行为事件；每条事件会写入 {@code student_behavior_event}，前端按 studentNo
 * 更新座位状态。 教师（持有 review:manage）可发送 {@code {"type":"TEACHER_MESSAGE","content":"..."}}，广播给同一会话的所有连接。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ClassroomWebSocketHandler extends TextWebSocketHandler {

    private static final DateTimeFormatter DATE_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** 心跳发送间隔（秒）：定期发送 WebSocket ping 帧，浏览器协议栈会自动回 pong */
    private static final long HEARTBEAT_INTERVAL_SECONDS = 25;

    /** 心跳超时（秒）：超过该时间未收到 pong / 任何消息则判定连接失效并关闭 */
    private static final long HEARTBEAT_TIMEOUT_SECONDS = 60;

    /** 单帧文本上限（字节）：防止超大消息占用解析/广播资源 */
    private static final int MAX_TEXT_FRAME_BYTES = 4096;

    /** 教师提醒内容最大长度（字符） */
    private static final int MAX_TEACHER_MESSAGE_LENGTH = 200;

    private final ClassroomService classroomService;

    private final JwtUtil jwtUtil;

    private final RbacService rbacService;

    private final ObjectMapper objectMapper;

    private final Map<Long, Set<WebSocketSession>> rooms = new ConcurrentHashMap<>();

    /** 已启动脚本的会话，避免同一会话多个连接重复回放 */
    private final Set<Long> scheduledSessions = ConcurrentHashMap.newKeySet();

    /** 每个连接最近一次活跃时间（收到 pong 或业务消息），用于心跳超时判定 */
    private final Map<String, Long> lastSeenAt = new ConcurrentHashMap<>();

    /** 每个连接的心跳定时任务，连接关闭时取消 */
    private final Map<String, ScheduledFuture<?>> heartbeats = new ConcurrentHashMap<>();

    /** 每个课堂已排程的脚本任务（含收尾任务），课堂结束时取消 */
    private final Map<Long, List<ScheduledFuture<?>>> scriptTasks = new ConcurrentHashMap<>();

    /** 脚本回放/广播调度器（与心跳分离，避免脚本或慢客户端阻塞心跳导致误杀连接） */
    private final ScheduledExecutorService scriptScheduler =
            Executors.newScheduledThreadPool(2, daemonFactory("classroom-ws-script"));

    /** 心跳调度器（单线程专用于 ping/超时检查） */
    private final ScheduledExecutorService heartbeatScheduler =
            Executors.newSingleThreadScheduledExecutor(daemonFactory("classroom-ws-heartbeat"));

    private static ThreadFactory daemonFactory(String prefix) {
        AtomicInteger counter = new AtomicInteger();
        return runnable -> {
            Thread thread = new Thread(runnable, prefix + "-" + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        try {
            Long sessionId = queryLong(session, "sessionId");
            String token = query(session, "token");
            if (sessionId == null || token == null) {
                close(session, "缺少 sessionId 或 token");
                return;
            }
            LoginUser tokenUser = jwtUtil.parseToken(token);
            // 与 JwtAuthenticationFilter 同口径：回查用户（逻辑删除即拒绝）并校验 token_version
            SysUser query = new SysUser();
            query.setId(tokenUser.getId());
            query.setUsername(tokenUser.getUsername());
            query.setRealName(tokenUser.getRealName());
            UserAuthorityVO authority = rbacService.loadAuthority(query);
            if (JwtUtil.isTokenVersionStale(
                    tokenUser.getTokenVersion(), authority.getTokenVersion())) {
                close(session, "登录状态已失效，请重新登录");
                return;
            }
            LoginUser user =
                    LoginUser.builder()
                            .id(authority.getUserId())
                            .username(authority.getUsername())
                            .realName(authority.getRealName())
                            .roles(authority.getRoles())
                            .permissions(authority.getPermissions())
                            .tokenVersion(authority.getTokenVersion())
                            .build();
            ClassroomSession classroom = classroomService.sessionForWebSocket(sessionId, user);

            session.getAttributes().put("sessionId", sessionId);
            session.getAttributes().put("studentCount", classroom.getStudentCount());
            session.getAttributes()
                    .put(
                            "canManageReview",
                            authority.getPermissions() != null
                                    && authority
                                            .getPermissions()
                                            .contains(PermissionCodes.REVIEW_MANAGE));
            rooms.computeIfAbsent(sessionId, key -> ConcurrentHashMap.newKeySet()).add(session);

            Map<String, Object> connected = new LinkedHashMap<>();
            connected.put("type", "CONNECTED");
            connected.put("sessionId", sessionId);
            connected.put("studentCount", classroom.getStudentCount());
            connected.put("mode", classroom.getMode());
            send(session, connected);

            // 断线重连时补发已落库事件，再继续实时流（带事件 id，便于前端精确去重）
            for (ClassroomEventVO event : classroomService.events(sessionId, user)) {
                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("type", "EVENT");
                payload.put("id", event.getId());
                payload.put("sessionId", sessionId);
                payload.put("studentNo", event.getStudentNo());
                payload.put("behavior", event.getBehavior());
                payload.put(
                        "occurredAt",
                        event.getOccurredAt() == null
                                ? null
                                : event.getOccurredAt().format(DATE_TIME));
                payload.put("payload", event.getPayload());
                send(session, payload);
            }

            scheduleScript(classroom);
            startHeartbeat(session);
        } catch (Exception e) {
            log.warn("虚拟课堂 WebSocket 握手失败: {}", e.getMessage());
            close(session, "认证失败或无权限");
        }
    }

    /** 启动心跳：定时发送 ping，长时间未收到 pong 则主动关闭，触发前端重连 */
    private void startHeartbeat(WebSocketSession session) {
        String sessionKey = session.getId();
        lastSeenAt.put(sessionKey, System.currentTimeMillis());
        ScheduledFuture<?> future =
                heartbeatScheduler.scheduleAtFixedRate(
                        () -> {
                            try {
                                if (!session.isOpen()) {
                                    stopHeartbeat(sessionKey);
                                    return;
                                }
                                long idleMs =
                                        System.currentTimeMillis()
                                                - lastSeenAt.getOrDefault(sessionKey, 0L);
                                if (idleMs > TimeUnit.SECONDS.toMillis(HEARTBEAT_TIMEOUT_SECONDS)) {
                                    log.info("虚拟课堂 WebSocket 心跳超时，关闭连接: {}", sessionKey);
                                    stopHeartbeat(sessionKey);
                                    closeWith(session, CloseStatus.GOING_AWAY.withReason("心跳超时"));
                                    return;
                                }
                                synchronized (session) {
                                    if (session.isOpen()) {
                                        session.sendMessage(new PingMessage());
                                    }
                                }
                            } catch (Exception e) {
                                // 捕获异常避免 ScheduledExecutorService 停止后续心跳
                                log.debug("WebSocket 心跳异常: {}", e.getMessage());
                            }
                        },
                        HEARTBEAT_INTERVAL_SECONDS,
                        HEARTBEAT_INTERVAL_SECONDS,
                        TimeUnit.SECONDS);
        ScheduledFuture<?> previous = heartbeats.put(sessionKey, future);
        if (previous != null) {
            previous.cancel(false);
        }
    }

    private void stopHeartbeat(String sessionKey) {
        ScheduledFuture<?> future = heartbeats.remove(sessionKey);
        if (future != null) {
            future.cancel(false);
        }
        lastSeenAt.remove(sessionKey);
    }

    @Override
    public void handlePongMessage(WebSocketSession session, PongMessage message) {
        lastSeenAt.put(session.getId(), System.currentTimeMillis());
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
            List<ScheduledFuture<?>> tasks = new ArrayList<>();
            for (ClassroomScriptEvent event : script) {
                delay += Math.max(300, event.getDelayMs());
                tasks.add(
                        scriptScheduler.schedule(
                                () -> emit(sessionId, event), delay, TimeUnit.MILLISECONDS));
            }
            long finishDelay = delay + 800;
            tasks.add(
                    scriptScheduler.schedule(
                            () -> finishScript(sessionId), finishDelay, TimeUnit.MILLISECONDS));
            scriptTasks.put(sessionId, tasks);
        } catch (Exception e) {
            log.warn("虚拟课堂脚本解析失败: sessionId={}", sessionId, e);
            cleanupSession(sessionId, CloseStatus.POLICY_VIOLATION, "课堂脚本解析失败");
        }
    }

    private void finishScript(Long sessionId) {
        try {
            Map<String, Object> end = new LinkedHashMap<>();
            end.put("type", "CLASSROOM_END");
            end.put("sessionId", sessionId);
            end.put("occurredAt", LocalDateTime.now().format(DATE_TIME));
            broadcast(sessionId, end);
            classroomService.finish(sessionId);
        } catch (Exception e) {
            log.warn("虚拟课堂收尾失败: sessionId={}", sessionId, e);
        } finally {
            cleanupSession(sessionId, CloseStatus.NORMAL, "课堂已结束");
        }
    }

    private void emit(Long sessionId, ClassroomScriptEvent event) {
        if (!classroomService.isActive(sessionId)) {
            return;
        }
        try {
            ClassroomEventVO saved =
                    classroomService.recordEvent(
                            sessionId,
                            event.getStudentNo(),
                            event.getBehavior(),
                            event.getPayload() == null
                                    ? null
                                    : objectMapper.writeValueAsString(event.getPayload()));
            if (saved == null) {
                return;
            }
            broadcastRecordedEvent(sessionId, saved);
        } catch (Exception e) {
            log.warn("虚拟课堂事件推送失败: sessionId={}", sessionId, e);
        }
    }

    /** 广播一条已落库的行为事件（脚本事件与教师纪律提醒共用） */
    private void broadcastRecordedEvent(Long sessionId, ClassroomEventVO saved) {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("type", "EVENT");
        message.put("id", saved.getId());
        message.put("sessionId", sessionId);
        message.put("studentNo", saved.getStudentNo());
        message.put("behavior", saved.getBehavior());
        message.put(
                "occurredAt",
                saved.getOccurredAt() == null ? null : saved.getOccurredAt().format(DATE_TIME));
        message.put("payload", saved.getPayload());
        broadcast(sessionId, message);
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        Long sessionId = (Long) session.getAttributes().get("sessionId");
        if (sessionId == null) {
            return;
        }
        lastSeenAt.put(session.getId(), System.currentTimeMillis());
        if (message.getPayloadLength() > MAX_TEXT_FRAME_BYTES) {
            return;
        }
        try {
            JsonNode node = objectMapper.readTree(message.getPayload());
            String type = node.path("type").asText();
            if ("TEACHER_MESSAGE".equals(type)) {
                handleTeacherMessage(session, sessionId, node);
            } else if ("CALL_ON_STUDENT".equals(type)) {
                handleCallOnStudent(session, sessionId, node);
            } else if ("DISCIPLINE".equals(type)) {
                handleDiscipline(session, sessionId, node);
            }
        } catch (Exception e) {
            log.debug("忽略无法解析的 WebSocket 消息: {}", message.getPayload());
        }
    }

    /** 教师提醒：校验权限、课堂活跃与长度后广播 */
    private void handleTeacherMessage(WebSocketSession session, Long sessionId, JsonNode node) {
        // 服务端鉴权：只有持有 review:manage 的连接可以发送教师提醒 / 互动指令
        if (!canInteract(session, sessionId)) {
            return;
        }
        String content = node.path("content").asText("").trim();
        if (content.isEmpty() || content.length() > MAX_TEACHER_MESSAGE_LENGTH) {
            return;
        }
        Map<String, Object> reply = new LinkedHashMap<>();
        reply.put("type", "TEACHER_MESSAGE");
        reply.put("sessionId", sessionId);
        reply.put("content", content);
        reply.put("occurredAt", LocalDateTime.now().format(DATE_TIME));
        broadcast(sessionId, reply);
    }

    /** 请学生回答：按教师提问（可选）生成虚拟学生回答并广播（前端做语音播报） */
    private void handleCallOnStudent(WebSocketSession session, Long sessionId, JsonNode node) {
        if (!canInteract(session, sessionId)) {
            return;
        }
        Integer studentNo = validStudentNo(session, node.path("studentNo"));
        if (studentNo == null) {
            return;
        }
        String question = node.path("question").asText("").trim();
        if (question.length() > MAX_TEACHER_MESSAGE_LENGTH) {
            question = question.substring(0, MAX_TEACHER_MESSAGE_LENGTH);
        }
        Map<String, Object> reply = new LinkedHashMap<>();
        reply.put("type", "STUDENT_ANSWER");
        reply.put("sessionId", sessionId);
        reply.put("studentNo", studentNo);
        reply.put("content", ClassroomInteractionReplies.answerFor(studentNo, question));
        reply.put("occurredAt", LocalDateTime.now().format(DATE_TIME));
        broadcast(sessionId, reply);
    }

    /** 纪律提醒：把该生座位重置为 FOCUS（落库并广播 EVENT），再广播提醒文案 */
    private void handleDiscipline(WebSocketSession session, Long sessionId, JsonNode node) {
        if (!canInteract(session, sessionId)) {
            return;
        }
        Integer studentNo = validStudentNo(session, node.path("studentNo"));
        if (studentNo == null) {
            return;
        }
        try {
            ClassroomEventVO saved =
                    classroomService.recordEvent(
                            sessionId,
                            studentNo,
                            "FOCUS",
                            objectMapper.writeValueAsString(
                                    Map.of("source", "teacher-discipline")));
            if (saved != null) {
                broadcastRecordedEvent(sessionId, saved);
            }
        } catch (Exception e) {
            log.debug("纪律提醒事件落库失败: {}", e.getMessage());
        }
        Map<String, Object> reply = new LinkedHashMap<>();
        reply.put("type", "DISCIPLINE");
        reply.put("sessionId", sessionId);
        reply.put("studentNo", studentNo);
        reply.put("content", ClassroomInteractionReplies.disciplineFor(studentNo));
        reply.put("occurredAt", LocalDateTime.now().format(DATE_TIME));
        broadcast(sessionId, reply);
    }

    /** 教师互动权限 + 课堂活跃校验 */
    private boolean canInteract(WebSocketSession session, Long sessionId) {
        return Boolean.TRUE.equals(session.getAttributes().get("canManageReview"))
                && classroomService.isActive(sessionId);
    }

    /** 校验回调里的 studentNo 在 1..studentCount 范围内 */
    private Integer validStudentNo(WebSocketSession session, JsonNode node) {
        if (node == null || !node.isIntegralNumber()) {
            return null;
        }
        int studentNo = node.asInt();
        Object countAttr = session.getAttributes().get("studentCount");
        int studentCount = countAttr instanceof Integer value ? value : 30;
        return studentNo >= 1 && studentNo <= studentCount ? studentNo : null;
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        stopHeartbeat(session.getId());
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

    /** 课堂结束（REST /end 或脚本收尾）时关闭房间连接并取消未执行的脚本任务 */
    @EventListener
    public void onClassroomEnded(ClassroomEndedEvent event) {
        cleanupSession(event.sessionId(), CloseStatus.NORMAL, "课堂已结束");
    }

    private void cleanupSession(Long sessionId, CloseStatus status, String reason) {
        List<ScheduledFuture<?>> tasks = scriptTasks.remove(sessionId);
        if (tasks != null) {
            for (ScheduledFuture<?> task : tasks) {
                task.cancel(false);
            }
        }
        scheduledSessions.remove(sessionId);
        Set<WebSocketSession> room = rooms.remove(sessionId);
        if (room != null) {
            for (WebSocketSession session : room) {
                stopHeartbeat(session.getId());
                closeWith(session, status.withReason(reason));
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

    private void close(WebSocketSession session, String reason) {
        closeWith(session, CloseStatus.POLICY_VIOLATION.withReason(reason));
    }

    private void closeWith(WebSocketSession session, CloseStatus status) {
        try {
            if (session.isOpen()) {
                session.close(status);
            }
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
        scriptScheduler.shutdownNow();
        heartbeatScheduler.shutdownNow();
    }
}
