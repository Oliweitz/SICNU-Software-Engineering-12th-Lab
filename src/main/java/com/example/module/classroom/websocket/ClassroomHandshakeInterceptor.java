package com.example.module.classroom.websocket;

import com.example.common.constants.PermissionCodes;
import com.example.module.classroom.entity.ClassroomSession;
import com.example.module.classroom.service.ClassroomService;
import com.example.module.user.dto.UserAuthorityVO;
import com.example.module.user.entity.SysUser;
import com.example.module.user.service.RbacService;
import com.example.security.JwtUtil;
import com.example.security.LoginUser;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.util.MultiValueMap;
import org.springframework.util.StringUtils;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * 虚拟课堂 WebSocket 握手前置鉴权（解决「假连接 / HTTP 200 伪装升级」）
 *
 * <p>在 HTTP 升级为 WebSocket 之前校验 {@code sessionId}、JWT 签名/过期、用户存在性与 token_version， 并复用 {@code
 * ClassroomService.sessionForWebSocket} 校验会话访问权限；校验失败直接返回 HTTP 401/403 拒绝握手（客户端不会收到 101 Switching
 * Protocols），通过后把认证/会话信息放入 WebSocketSession attributes 供 {@link ClassroomWebSocketHandler}
 * 使用，避免连接建立后再关闭造成“假连接”。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ClassroomHandshakeInterceptor implements HandshakeInterceptor {

    public static final String ATTR_SESSION_ID = "sessionId";

    public static final String ATTR_STUDENT_COUNT = "studentCount";

    public static final String ATTR_CAN_MANAGE_REVIEW = "canManageReview";

    public static final String ATTR_LOGIN_USER = "loginUser";

    public static final String ATTR_CLASSROOM = "classroom";

    private final JwtUtil jwtUtil;

    private final RbacService rbacService;

    private final ClassroomService classroomService;

    @Override
    public boolean beforeHandshake(
            ServerHttpRequest request,
            ServerHttpResponse response,
            WebSocketHandler wsHandler,
            Map<String, Object> attributes) {
        MultiValueMap<String, String> params =
                UriComponentsBuilder.fromUri(request.getURI()).build().getQueryParams();
        String sessionIdRaw = params.getFirst("sessionId");
        String token = params.getFirst("token");
        if (!StringUtils.hasText(sessionIdRaw) || !StringUtils.hasText(token)) {
            reject(response, HttpStatus.UNAUTHORIZED);
            log.warn("虚拟课堂 WebSocket 握手被拒绝：缺少 sessionId 或 token");
            return false;
        }
        Long sessionId;
        try {
            sessionId = Long.valueOf(sessionIdRaw);
        } catch (NumberFormatException e) {
            reject(response, HttpStatus.UNAUTHORIZED);
            log.warn("虚拟课堂 WebSocket 握手被拒绝：sessionId 非法");
            return false;
        }
        LoginUser tokenUser;
        try {
            tokenUser = jwtUtil.parseToken(token);
        } catch (RuntimeException e) {
            reject(response, HttpStatus.UNAUTHORIZED);
            log.warn("虚拟课堂 WebSocket 握手被拒绝：令牌无效或已过期 sessionId={}", sessionId);
            return false;
        }
        try {
            // 与 JwtAuthenticationFilter 同口径：回查用户（逻辑删除即拒绝）并校验 token_version
            SysUser query = new SysUser();
            query.setId(tokenUser.getId());
            query.setUsername(tokenUser.getUsername());
            query.setRealName(tokenUser.getRealName());
            UserAuthorityVO authority = rbacService.loadAuthority(query);
            if (JwtUtil.isTokenVersionStale(
                    tokenUser.getTokenVersion(), authority.getTokenVersion())) {
                reject(response, HttpStatus.UNAUTHORIZED);
                log.warn("虚拟课堂 WebSocket 握手被拒绝：登录状态已失效 sessionId={}", sessionId);
                return false;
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
            attributes.put(ATTR_SESSION_ID, sessionId);
            attributes.put(ATTR_STUDENT_COUNT, classroom.getStudentCount());
            attributes.put(
                    ATTR_CAN_MANAGE_REVIEW,
                    authority.getPermissions() != null
                            && authority.getPermissions().contains(PermissionCodes.REVIEW_MANAGE));
            attributes.put(ATTR_LOGIN_USER, user);
            attributes.put(ATTR_CLASSROOM, classroom);
            return true;
        } catch (RuntimeException e) {
            reject(response, HttpStatus.FORBIDDEN);
            log.warn(
                    "虚拟课堂 WebSocket 握手被拒绝：无会话访问权限或会话不存在 sessionId={}, reason={}",
                    sessionId,
                    e.getMessage());
            return false;
        }
    }

    @Override
    public void afterHandshake(
            ServerHttpRequest request,
            ServerHttpResponse response,
            WebSocketHandler wsHandler,
            Exception exception) {
        // 无需处理
    }

    private static void reject(ServerHttpResponse response, HttpStatus status) {
        response.setStatusCode(status);
    }
}
