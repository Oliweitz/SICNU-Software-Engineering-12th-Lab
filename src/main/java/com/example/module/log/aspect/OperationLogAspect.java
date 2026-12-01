package com.example.module.log.aspect;

import com.example.common.BizException;
import com.example.common.Result;
import com.example.common.ResultCode;
import com.example.module.log.entity.SysLog;
import com.example.module.log.service.LogService;
import com.example.module.log.support.LogSanitizer;
import com.example.security.LoginUser;
import com.example.security.UserContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.aspectj.lang.reflect.MethodSignature;
import org.slf4j.MDC;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.validation.BindingResult;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.multipart.MultipartFile;

/**
 * 操作日志切面：为所有 Controller 请求自动记录统一格式日志
 *
 * <p>日志字段遵循常见组织方式：时间、级别、类型、模块、操作人、IP、方法 / 路径、参数、 HTTP 状态、业务码、耗时、异常摘要、User-Agent、TraceId。
 *
 * <p>分类规则：
 *
 * <ul>
 *   <li>登录 / 统一认证接口 → {@code LOGIN}；认证失败也记登录日志，便于审计暴力破解
 *   <li>请求抛出异常 → {@code EXCEPTION}（登录接口除外）；业务异常 WARN，未知异常 ERROR
 *   <li>其余接口 → {@code OPERATION}
 * </ul>
 *
 * <p>日志写库异步执行，失败不影响业务；日志查询接口自身不记录，避免自我放大。
 */
@Slf4j
@Aspect
@Component
@RequiredArgsConstructor
public class OperationLogAspect {

    private static final int MAX_PARAMS_LENGTH = 4000;

    private static final int MAX_ERROR_LENGTH = 1000;

    private static final int MAX_USER_AGENT_LENGTH = 500;

    private final LogService logService;

    private final ObjectMapper objectMapper;

    @Pointcut(
            "execution(public * com.example.module..controller..*.*(..))"
                    + " && !within(com.example.module.log.controller.LogController)")
    public void controllerMethods() {}

    @Around("controllerMethods()")
    public Object around(ProceedingJoinPoint joinPoint) throws Throwable {
        HttpServletRequest request = currentRequest();
        if (request == null) {
            return joinPoint.proceed();
        }

        long start = System.currentTimeMillis();
        String uri = request.getRequestURI();
        boolean loginRequest = isLoginRequest(uri);

        int httpStatus = 200;
        int resultCode = ResultCode.SUCCESS.getCode();
        boolean success = true;
        String level = "INFO";
        String errorMessage = null;
        String logType = loginRequest ? "LOGIN" : "OPERATION";

        try {
            Object result = joinPoint.proceed();
            ResultInfo info = extractResult(result);
            httpStatus = info.httpStatus();
            resultCode = info.resultCode();
            success = info.success();
            if (!success) {
                level = httpStatus >= 500 ? "ERROR" : "WARN";
            }
            return result;
        } catch (BizException e) {
            success = false;
            resultCode = e.getResultCode().getCode();
            httpStatus = httpStatusOf(e.getResultCode());
            level = "WARN";
            errorMessage =
                    LogSanitizer.truncate(
                            LogSanitizer.maskPiiInText(e.getMessage()), MAX_ERROR_LENGTH);
            if (!loginRequest) {
                logType = "EXCEPTION";
            }
            throw e;
        } catch (Throwable e) {
            success = false;
            resultCode = ResultCode.INTERNAL_ERROR.getCode();
            httpStatus = 500;
            level = "ERROR";
            errorMessage =
                    LogSanitizer.truncate(
                            LogSanitizer.maskPiiInText(
                                    e.getClass().getSimpleName()
                                            + (StringUtils.hasText(e.getMessage())
                                                    ? ": " + e.getMessage()
                                                    : "")),
                            MAX_ERROR_LENGTH);
            if (!loginRequest) {
                logType = "EXCEPTION";
            }
            throw e;
        } finally {
            record(
                    joinPoint,
                    request,
                    uri,
                    logType,
                    level,
                    success,
                    httpStatus,
                    resultCode,
                    errorMessage,
                    (int) Math.min(Integer.MAX_VALUE, System.currentTimeMillis() - start));
        }
    }

    @SuppressWarnings("PMD.NullAssignment")
    private void record(
            ProceedingJoinPoint joinPoint,
            HttpServletRequest request,
            String uri,
            String logType,
            String level,
            boolean success,
            int httpStatus,
            int resultCode,
            String errorMessage,
            int durationMs) {
        try {
            JsonNode params = buildParams(joinPoint.getArgs(), request);
            LoginUser current = UserContext.get();

            SysLog entry = new SysLog();
            entry.setLogType(logType);
            entry.setLogLevel(level);
            entry.setModule(moduleOf(uri));
            entry.setAction(actionOf(request.getMethod(), uri, joinPoint));
            entry.setTraceId(traceId());
            entry.setUserId(current == null ? null : current.getId());
            entry.setUsername(
                    current != null && StringUtils.hasText(current.getUsername())
                            ? current.getUsername()
                            : extractUsername(params));
            entry.setIp(clientIp(request));
            entry.setMethod(request.getMethod());
            entry.setUri(LogSanitizer.truncate(uri, 255));
            entry.setParams(LogSanitizer.truncate(toJson(params), MAX_PARAMS_LENGTH));
            entry.setHttpStatus(httpStatus);
            entry.setResultCode(resultCode);
            entry.setSuccess(success ? 1 : 0);
            entry.setDurationMs(durationMs);
            entry.setErrorMessage(errorMessage);
            entry.setUserAgent(
                    LogSanitizer.truncate(request.getHeader("User-Agent"), MAX_USER_AGENT_LENGTH));
            logService.record(entry);
        } catch (Exception e) {
            // 日志切面自身的异常绝不能再抛给业务请求
            log.warn("记录系统日志失败: uri={}", uri, e);
        }
    }

    /** 从 Controller 返回值中解析 HTTP 状态、业务码与成功标记 */
    private ResultInfo extractResult(Object result) {
        if (result instanceof ResponseEntity<?> response) {
            int status = response.getStatusCode().value();
            Object body = response.getBody();
            if (body instanceof Result<?> resultBody) {
                return new ResultInfo(
                        status,
                        resultBody.getCode(),
                        resultBody.getCode() == ResultCode.SUCCESS.getCode());
            }
            return new ResultInfo(status, status, status < 400);
        }
        if (result instanceof Result<?> resultBody) {
            return new ResultInfo(
                    200,
                    resultBody.getCode(),
                    resultBody.getCode() == ResultCode.SUCCESS.getCode());
        }
        return new ResultInfo(200, ResultCode.SUCCESS.getCode(), true);
    }

    private int httpStatusOf(ResultCode code) {
        return switch (code) {
            case UNAUTHORIZED -> 401;
            case FORBIDDEN -> 403;
            default -> 200;
        };
    }

    /** 组装请求参数：查询串 + 方法参数（过滤 Servlet / 文件 / 绑定结果对象） */
    private JsonNode buildParams(Object[] args, HttpServletRequest request) {
        ObjectNode root = JsonNodeFactory.instance.objectNode();
        Map<String, String[]> query = request.getParameterMap();
        if (query != null && !query.isEmpty()) {
            root.set("query", objectMapper.valueToTree(query));
        }

        List<Object> bodyArgs = new ArrayList<>();
        Arrays.stream(args)
                .filter(
                        arg ->
                                !(arg instanceof ServletRequest)
                                        && !(arg instanceof ServletResponse)
                                        && !(arg instanceof MultipartFile)
                                        && !(arg instanceof BindingResult)
                                        && !(arg instanceof MultipartFile[]))
                .forEach(bodyArgs::add);
        if (!bodyArgs.isEmpty()) {
            Object body = bodyArgs.size() == 1 ? bodyArgs.get(0) : bodyArgs;
            root.set("body", objectMapper.valueToTree(body));
        }
        return LogSanitizer.sanitize(root);
    }

    private String extractUsername(JsonNode params) {
        String username = findText(params, "username");
        if (StringUtils.hasText(username)) {
            return LogSanitizer.truncate(username, 50);
        }
        for (String key : List.of("phone", "mobile", "email", "contact")) {
            String value = findText(params, key);
            if (StringUtils.hasText(value)) {
                return LogSanitizer.truncate(value, 50);
            }
        }
        return null;
    }

    private String findText(JsonNode node, String fieldName) {
        if (node == null) {
            return null;
        }
        if (node.isObject()) {
            JsonNode direct = node.get(fieldName);
            if (direct != null && direct.isTextual() && StringUtils.hasText(direct.asText())) {
                return direct.asText();
            }
            var fields = node.fields();
            while (fields.hasNext()) {
                String found = findText(fields.next().getValue(), fieldName);
                if (StringUtils.hasText(found)) {
                    return found;
                }
            }
        } else if (node.isArray()) {
            for (JsonNode item : node) {
                String found = findText(item, fieldName);
                if (StringUtils.hasText(found)) {
                    return found;
                }
            }
        }
        return null;
    }

    private String moduleOf(String uri) {
        String prefix = uri.startsWith("/api/v1/") ? uri.substring("/api/v1/".length()) : uri;
        String segment = prefix.contains("/") ? prefix.substring(0, prefix.indexOf('/')) : prefix;
        return switch (segment) {
            case "auth", "rbac", "users" -> "user";
            case "clazzes" -> "clazz";
            case "tasks" -> "task";
            case "trials" -> "trial";
            case "reports" -> "report";
            case "reviews" -> "review";
            case "resources", "question-bank" -> "resource";
            case "dicts" -> "dict";
            case "stats" -> "stats";
            case "certs", "certificates" -> "cert";
            case "classrooms" -> "classroom";
            case "logs" -> "log";
            default -> "system";
        };
    }

    /** 常见接口给中文描述，其余回退为「Controller.方法名」，便于检索 */
    private String actionOf(String method, String uri, ProceedingJoinPoint joinPoint) {
        String key = method + " " + uri;
        String action =
                switch (key) {
                    case "POST /api/v1/auth/login" -> "账号密码登录";
                    case "POST /api/v1/auth/login/code" -> "手机号/邮箱验证码登录";
                    case "POST /api/v1/auth/code/send" -> "发送验证码";
                    case "POST /api/v1/auth/register" -> "用户注册";
                    case "POST /api/v1/auth/password/reset" -> "重置密码";
                    case "GET /api/v1/auth/captcha" -> "获取图形验证码";
                    case "GET /api/v1/auth/cas/login" -> "发起统一身份认证";
                    case "GET /api/v1/auth/cas/callback" -> "统一认证回调";
                    case "POST /api/v1/auth/cas/exchange" -> "统一认证换取令牌";
                    case "GET /api/v1/rbac/me" -> "查询当前授权";
                    case "GET /api/v1/rbac/permissions" -> "查询全部权限点";
                    case "GET /api/v1/rbac/roles" -> "查询角色授权";
                    case "GET /api/v1/rbac/users" -> "查询用户授权列表";
                    case "GET /api/v1/users/me" -> "查看个人资料";
                    case "PUT /api/v1/users/me" -> "修改个人资料";
                    case "GET /api/v1/clazzes" -> "查询班级列表";
                    case "POST /api/v1/clazzes" -> "创建班级";
                    case "GET /api/v1/tasks" -> "查询试讲任务列表";
                    case "POST /api/v1/tasks" -> "发布试讲任务";
                    case "GET /api/v1/trials" -> "查询试讲记录";
                    case "POST /api/v1/trials" -> "提交试讲";
                    case "GET /api/v1/logs" -> "查询系统日志";
                    case "GET /api/v1/resources" -> "查询教学资源";
                    case "POST /api/v1/resources" -> "新建教学资源";
                    case "GET /api/v1/question-bank" -> "查询题库";
                    case "POST /api/v1/question-bank" -> "新建题目";
                    case "GET /api/v1/reviews" -> "查询批阅记录";
                    case "POST /api/v1/reviews" -> "提交教师批阅";
                    case "GET /api/v1/stats/global" -> "查看全局统计";
                    case "GET /api/v1/certs" -> "查询达标证书";
                    case "POST /api/v1/classrooms" -> "创建虚拟课堂";
                    default -> null;
                };
        if (action != null) {
            return action;
        }
        if (uri.startsWith("/api/v1/rbac/roles/")) {
            return "覆盖角色授权";
        }
        if (uri.startsWith("/api/v1/rbac/users/")) {
            return "维护用户级权限";
        }
        if (uri.startsWith("/api/v1/auth/cas/")) {
            return "统一身份认证";
        }
        if (uri.startsWith("/api/v1/dicts")) {
            return "查询数据字典";
        }
        if (uri.startsWith("/api/v1/clazzes/")) {
            if (uri.endsWith("/student-candidates")) {
                return "搜索学生";
            }
            if (uri.contains("/students/")) {
                return "移出班级成员";
            }
            if (uri.endsWith("/students")) {
                return "GET".equals(method) ? "查询班级成员" : "添加班级成员";
            }
            return switch (method) {
                case "GET" -> "查看班级详情";
                case "PUT" -> "修改班级";
                case "DELETE" -> "删除班级";
                default -> "班级管理";
            };
        }
        if (uri.startsWith("/api/v1/tasks/")) {
            if (uri.endsWith("/close")) {
                return "关闭试讲任务";
            }
            return switch (method) {
                case "GET" -> "查看任务详情";
                case "PUT" -> "修改试讲任务";
                case "DELETE" -> "删除试讲任务";
                default -> "任务管理";
            };
        }
        if (uri.startsWith("/api/v1/trials/")) {
            return "查看试讲详情";
        }
        if (uri.startsWith("/api/v1/reports/")) {
            return "查看评测报告";
        }
        if (uri.startsWith("/api/v1/resources/")) {
            return switch (method) {
                case "GET" -> "查看教学资源";
                case "PUT" -> "修改教学资源";
                case "DELETE" -> "删除教学资源";
                default -> "教学资源管理";
            };
        }
        if (uri.startsWith("/api/v1/question-bank/")) {
            return switch (method) {
                case "GET" -> "查看题目";
                case "PUT" -> "修改题目";
                case "DELETE" -> "删除题目";
                default -> "题库管理";
            };
        }
        if (uri.startsWith("/api/v1/stats/class/")) {
            return uri.endsWith("/export") ? "导出班级成绩" : "查看班级统计";
        }
        if (uri.startsWith("/api/v1/stats/student/")) {
            return "查看学生统计";
        }
        if (uri.startsWith("/api/v1/certs/")) {
            return uri.endsWith("/download") ? "下载达标证书" : "查看达标证书";
        }
        if (uri.startsWith("/api/v1/classrooms/")) {
            if (uri.endsWith("/end")) {
                return "结束虚拟课堂";
            }
            if (uri.endsWith("/events")) {
                return "查看课堂事件";
            }
            return "查看虚拟课堂";
        }
        MethodSignature signature = (MethodSignature) joinPoint.getSignature();
        return signature.getDeclaringType().getSimpleName() + "." + signature.getName();
    }

    private boolean isLoginRequest(String uri) {
        return uri.equals("/api/v1/auth/login")
                || uri.equals("/api/v1/auth/login/code")
                || uri.startsWith("/api/v1/auth/cas/");
    }

    private String traceId() {
        String traceId = MDC.get("traceId");
        return StringUtils.hasText(traceId)
                ? traceId
                : UUID.randomUUID().toString().replace("-", "");
    }

    private String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        String ip =
                StringUtils.hasText(forwarded)
                        ? forwarded.split(",")[0].trim()
                        : request.getHeader("X-Real-IP");
        if (!StringUtils.hasText(ip)) {
            ip = request.getRemoteAddr();
        }
        if ("0:0:0:0:0:0:0:1".equals(ip)) {
            ip = "127.0.0.1";
        }
        return LogSanitizer.truncate(ip, 64);
    }

    private String toJson(JsonNode node) {
        try {
            return objectMapper.writeValueAsString(node);
        } catch (Exception e) {
            return "{}";
        }
    }

    private HttpServletRequest currentRequest() {
        if (RequestContextHolder.getRequestAttributes()
                instanceof ServletRequestAttributes attributes) {
            return attributes.getRequest();
        }
        return null;
    }

    private record ResultInfo(int httpStatus, int resultCode, boolean success) {}
}
