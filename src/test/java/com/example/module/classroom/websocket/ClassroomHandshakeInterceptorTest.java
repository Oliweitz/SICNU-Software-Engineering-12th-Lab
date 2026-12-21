package com.example.module.classroom.websocket;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.common.BizException;
import com.example.common.ResultCode;
import com.example.module.classroom.entity.ClassroomSession;
import com.example.module.classroom.service.ClassroomService;
import com.example.module.user.dto.UserAuthorityVO;
import com.example.module.user.service.RbacService;
import com.example.security.JwtUtil;
import com.example.security.LoginUser;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;

/** WebSocket 握手前置鉴权：缺参/非法令牌 401、无会话权限/会话不存在 403、合法握手写入 attributes */
class ClassroomHandshakeInterceptorTest {

    private static final Long SESSION_ID = 9L;

    private final AtomicReference<HttpStatusCode> status = new AtomicReference<>();

    @Test
    @DisplayName("缺少 sessionId/token：拒绝握手并返回 401")
    void rejectsMissingParameters() {
        ClassroomHandshakeInterceptor interceptor =
                new ClassroomHandshakeInterceptor(
                        stubJwt(), stubRbac(List.of()), stubClassroom(false));

        assertFalse(
                interceptor.beforeHandshake(
                        request("sessionId=" + SESSION_ID), response(), null, new HashMap<>()));
        assertEquals(HttpStatus.UNAUTHORIZED, status.get());
    }

    @Test
    @DisplayName("令牌非法/过期：拒绝握手并返回 401，不建立连接（避免假连接）")
    void rejectsInvalidToken() {
        JwtUtil jwt =
                new JwtUtil() {
                    @Override
                    public LoginUser parseToken(String token) {
                        throw new BizException(ResultCode.UNAUTHORIZED, "令牌无效或已过期");
                    }
                };
        ClassroomHandshakeInterceptor interceptor =
                new ClassroomHandshakeInterceptor(jwt, stubRbac(List.of()), stubClassroom(false));

        assertFalse(
                interceptor.beforeHandshake(
                        request("sessionId=" + SESSION_ID + "&token=bad"),
                        response(),
                        null,
                        new HashMap<>()));
        assertEquals(HttpStatus.UNAUTHORIZED, status.get());
    }

    @Test
    @DisplayName("无会话访问权限/会话不存在：拒绝握手并返回 403")
    void rejectsUnauthorizedSession() {
        ClassroomHandshakeInterceptor interceptor =
                new ClassroomHandshakeInterceptor(
                        stubJwt(), stubRbac(List.of("trial:read")), stubClassroom(true));

        assertFalse(
                interceptor.beforeHandshake(
                        request("sessionId=" + SESSION_ID + "&token=ok"),
                        response(),
                        null,
                        new HashMap<>()));
        assertEquals(HttpStatus.FORBIDDEN, status.get());
    }

    @Test
    @DisplayName("合法握手：返回 true 并把用户/会话/教师权限写入 attributes")
    void acceptsValidHandshakeAndPopulatesAttributes() {
        ClassroomHandshakeInterceptor interceptor =
                new ClassroomHandshakeInterceptor(
                        stubJwt(),
                        stubRbac(List.of("trial:read", "review:manage")),
                        stubClassroom(false));
        Map<String, Object> attributes = new HashMap<>();

        boolean accepted =
                interceptor.beforeHandshake(
                        request("sessionId=" + SESSION_ID + "&token=ok"),
                        response(),
                        null,
                        attributes);

        assertTrue(accepted);
        assertNull(status.get(), "合法握手不应设置错误状态码");
        assertEquals(SESSION_ID, attributes.get(ClassroomHandshakeInterceptor.ATTR_SESSION_ID));
        assertEquals(8, attributes.get(ClassroomHandshakeInterceptor.ATTR_STUDENT_COUNT));
        assertEquals(true, attributes.get(ClassroomHandshakeInterceptor.ATTR_CAN_MANAGE_REVIEW));
        assertTrue(
                attributes.get(ClassroomHandshakeInterceptor.ATTR_LOGIN_USER) instanceof LoginUser);
        assertTrue(
                attributes.get(ClassroomHandshakeInterceptor.ATTR_CLASSROOM)
                        instanceof ClassroomSession);
    }

    private ServerHttpRequest request(String query) {
        URI uri = URI.create("ws://localhost/ws/classroom?" + query);
        return (ServerHttpRequest)
                Proxy.newProxyInstance(
                        ServerHttpRequest.class.getClassLoader(),
                        new Class<?>[] {ServerHttpRequest.class},
                        (proxy, method, args) -> {
                            if ("getURI".equals(method.getName())) {
                                return uri;
                            }
                            if (method.getDeclaringClass() == Object.class) {
                                return method.getName().equals("hashCode")
                                        ? System.identityHashCode(proxy)
                                        : null;
                            }
                            return defaultValue(method.getReturnType());
                        });
    }

    private ServerHttpResponse response() {
        return (ServerHttpResponse)
                Proxy.newProxyInstance(
                        ServerHttpResponse.class.getClassLoader(),
                        new Class<?>[] {ServerHttpResponse.class},
                        (proxy, method, args) -> {
                            if ("setStatusCode".equals(method.getName())) {
                                status.set((HttpStatusCode) args[0]);
                                return null;
                            }
                            if (method.getDeclaringClass() == Object.class) {
                                return method.getName().equals("hashCode")
                                        ? System.identityHashCode(proxy)
                                        : null;
                            }
                            return defaultValue(method.getReturnType());
                        });
    }

    private JwtUtil stubJwt() {
        return new JwtUtil() {
            @Override
            public LoginUser parseToken(String token) {
                return LoginUser.builder()
                        .id(3L)
                        .username("student")
                        .realName("王同学")
                        .tokenVersion(0)
                        .build();
            }
        };
    }

    private RbacService stubRbac(List<String> permissions) {
        UserAuthorityVO authority =
                UserAuthorityVO.builder()
                        .userId(3L)
                        .username("student")
                        .realName("王同学")
                        .roles(List.of("STUDENT"))
                        .permissions(permissions)
                        .tokenVersion(0)
                        .build();
        return (RbacService)
                Proxy.newProxyInstance(
                        RbacService.class.getClassLoader(),
                        new Class<?>[] {RbacService.class},
                        (proxy, method, args) -> {
                            if ("loadAuthority".equals(method.getName())) {
                                return authority;
                            }
                            throw new UnsupportedOperationException(method.getName());
                        });
    }

    private ClassroomService stubClassroom(boolean forbidden) {
        ClassroomSession session = new ClassroomSession();
        session.setId(SESSION_ID);
        session.setStudentCount(8);
        session.setMode("SCRIPT");
        return (ClassroomService)
                Proxy.newProxyInstance(
                        ClassroomService.class.getClassLoader(),
                        new Class<?>[] {ClassroomService.class},
                        (proxy, method, args) -> {
                            if ("sessionForWebSocket".equals(method.getName())) {
                                if (forbidden) {
                                    throw new BizException(ResultCode.FORBIDDEN, "无权访问该课堂");
                                }
                                return session;
                            }
                            throw new UnsupportedOperationException(method.getName());
                        });
    }

    private static Object defaultValue(Class<?> type) {
        if (!type.isPrimitive()) {
            return null;
        }
        if (type == boolean.class) {
            return false;
        }
        if (type == long.class) {
            return 0L;
        }
        if (type == int.class) {
            return 0;
        }
        if (type == double.class) {
            return 0.0;
        }
        if (type == float.class) {
            return 0f;
        }
        if (type == short.class) {
            return (short) 0;
        }
        if (type == byte.class) {
            return (byte) 0;
        }
        if (type == char.class) {
            return '\0';
        }
        return null;
    }
}
