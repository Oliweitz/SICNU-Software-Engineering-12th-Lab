package com.example.module.log.support;

import com.example.module.log.entity.SysLog;
import com.example.module.log.service.LogService;
import com.example.security.LoginUser;
import com.example.security.UserContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 日志中心自身的访问审计
 *
 * <p>日志查询接口被 {@code OperationLogAspect} 排除以避免「查日志产生日志」的自我放大， 但「谁查询 /
 * 查看了哪些审计数据、谁导出了多少条」本身也是审计对象。本类为这类操作单独 写一条 {@code SYSTEM} 日志，与业务日志同表、同权限、可导出，形成闭环。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LogAuditRecorder {

    private static final int MAX_PARAMS_LENGTH = 4000;

    private final LogService logService;

    private final ObjectMapper objectMapper;

    /**
     * 记录一次日志中心访问
     *
     * @param request 当前请求（可为空）
     * @param action 操作描述（如「导出系统日志」）
     * @param params 查询条件 / 目标对象，落库前统一脱敏并截断
     * @param success 操作是否成功
     */
    public void record(HttpServletRequest request, String action, Object params, boolean success) {
        try {
            SysLog entry = new SysLog();
            entry.setLogType("SYSTEM");
            entry.setLogLevel(success ? "INFO" : "WARN");
            entry.setModule("log");
            entry.setAction(action);
            entry.setTraceId(MDC.get("traceId"));
            LoginUser user = UserContext.get();
            if (user != null) {
                entry.setUserId(user.getId());
                entry.setUsername(user.getUsername());
            }
            entry.setIp(clientIp(request));
            entry.setMethod(request == null ? "INTERNAL" : request.getMethod());
            entry.setUri(
                    request == null
                            ? "internal://log-audit"
                            : LogSanitizer.truncate(request.getRequestURI(), 255));
            entry.setParams(
                    LogSanitizer.truncate(
                            toJson(LogSanitizer.sanitize(objectMapper.valueToTree(params))),
                            MAX_PARAMS_LENGTH));
            entry.setHttpStatus(200);
            entry.setResultCode(0);
            entry.setSuccess(success ? 1 : 0);
            entry.setUserAgent(
                    request == null
                            ? null
                            : LogSanitizer.truncate(request.getHeader("User-Agent"), 500));
            logService.record(entry);
        } catch (Exception e) {
            // 访问审计失败不能影响日志中心本身的查询 / 导出
            log.warn("日志中心访问审计写入失败: action={}", action, e);
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return "{}";
        }
    }

    private String clientIp(HttpServletRequest request) {
        if (request == null) {
            return null;
        }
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
}
