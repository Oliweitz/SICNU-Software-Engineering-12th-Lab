package com.example.module.log.support;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.example.module.log.entity.SysLog;
import com.example.module.log.mapper.SysLogMapper;
import com.example.module.log.service.LogService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicLong;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 日志阈值告警（默认关闭，配置 webhook 后启用）
 *
 * <p>每 5 分钟巡检一次近 N 分钟的登录失败数与 ERROR 数，超过阈值即向 webhook 推送一条 文本消息（企业微信 / 钉钉机器人通用的 {@code msgtype=text}
 * 格式），并带冷却时间防止轰炸。 触发与发送结果都会写回 {@code sys_log}（SYSTEM / WARN），便于事后追溯。
 *
 * <p>配置示例见 application.yml 的 {@code app.log.alert.*}；不配置 {@code webhook-url} 或 {@code
 * enabled=false} 时完全不发网络请求。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LogAlertNotifier {

    private final SysLogMapper logMapper;

    private final LogService logService;

    private final ObjectMapper objectMapper;

    @Value("${app.log.alert.enabled:false}")
    private boolean enabled;

    @Value("${app.log.alert.webhook-url:}")
    private String webhookUrl;

    /** 统计窗口（分钟） */
    @Value("${app.log.alert.window-minutes:15}")
    private int windowMinutes;

    /** 窗口内登录失败次数阈值 */
    @Value("${app.log.alert.login-fail-threshold:20}")
    private int loginFailThreshold;

    /** 窗口内 ERROR 日志条数阈值 */
    @Value("${app.log.alert.error-threshold:50}")
    private int errorThreshold;

    /** 同类告警冷却时间（分钟） */
    @Value("${app.log.alert.cooldown-minutes:30}")
    private int cooldownMinutes;

    private final AtomicLong lastLoginAlertAt = new AtomicLong();

    private final AtomicLong lastErrorAlertAt = new AtomicLong();

    private final HttpClient httpClient =
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();

    /**
     * 巡检近 N 分钟的登录失败与 ERROR 日志，超过阈值时推送 webhook
     *
     * <p>默认关闭（{@code app.log.alert.enabled=false}）；未配置 webhook 或发送失败时 只记录应用日志，下一轮继续尝试，不影响业务请求。
     */
    @Scheduled(
            fixedDelayString = "${app.log.alert.check-interval-ms:300000}",
            initialDelayString = "${app.log.alert.initial-delay-ms:60000}")
    public void check() {
        if (!enabled) {
            return;
        }
        if (!StringUtils.hasText(webhookUrl)) {
            log.warn("日志告警已开启但未配置 app.log.alert.webhook-url，跳过本次巡检");
            return;
        }
        try {
            LocalDateTime since = LocalDateTime.now().minusMinutes(Math.max(1, windowMinutes));
            long loginFails =
                    logMapper.selectCount(
                            Wrappers.<SysLog>lambdaQuery()
                                    .eq(SysLog::getLogType, "LOGIN")
                                    .eq(SysLog::getSuccess, 0)
                                    .ge(SysLog::getCreatedAt, since));
            long errors =
                    logMapper.selectCount(
                            Wrappers.<SysLog>lambdaQuery()
                                    .eq(SysLog::getLogLevel, "ERROR")
                                    .ge(SysLog::getCreatedAt, since));

            maybeAlert(
                    "LOGIN_BRUTE_FORCE",
                    lastLoginAlertAt,
                    loginFailThreshold,
                    loginFails,
                    String.format(
                            "近 %d 分钟登录失败 %d 次，可能存在暴力破解，请检查登录日志",
                            Math.max(1, windowMinutes), loginFails));
            maybeAlert(
                    "ERROR_SPIKE",
                    lastErrorAlertAt,
                    errorThreshold,
                    errors,
                    String.format(
                            "近 %d 分钟 ERROR 日志 %d 条，请检查系统运行状态", Math.max(1, windowMinutes), errors));
        } catch (Exception e) {
            log.error("日志告警巡检失败（windowMinutes={}）", Math.max(1, windowMinutes), e);
        }
    }

    private void maybeAlert(
            String type, AtomicLong lastAlertAt, int threshold, long actual, String message) {
        if (actual < threshold) {
            return;
        }
        long now = System.currentTimeMillis();
        long cooldownMs = Math.max(1, cooldownMinutes) * 60_000L;
        long last = lastAlertAt.get();
        if (now - last < cooldownMs) {
            return;
        }
        if (!lastAlertAt.compareAndSet(last, now)) {
            return;
        }
        if (send(type, message)) {
            audit("触发日志告警：" + type, message + "（阈值 " + threshold + "）");
        } else {
            // 发送失败不占用冷却窗口，下一轮继续尝试
            lastAlertAt.set(last);
        }
    }

    private boolean send(String type, String message) {
        try {
            ObjectNode payload = objectMapper.createObjectNode();
            payload.put("msgtype", "text");
            payload.putObject("text").put("content", "【AI 试讲台日志告警】" + message);
            HttpRequest request =
                    HttpRequest.newBuilder(URI.create(webhookUrl))
                            .timeout(Duration.ofSeconds(5))
                            .header("Content-Type", "application/json; charset=UTF-8")
                            .POST(
                                    HttpRequest.BodyPublishers.ofString(
                                            objectMapper.writeValueAsString(payload),
                                            StandardCharsets.UTF_8))
                            .build();
            HttpResponse<String> response =
                    httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                log.warn("已发送日志告警: type={}, message={}", type, message);
                return true;
            }
            log.warn("日志告警 webhook 返回非 2xx: {} {}", response.statusCode(), response.body());
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("发送日志告警被中断（type={}）", type, e);
            return false;
        } catch (Exception e) {
            log.warn("发送日志告警失败（type={}）", type, e);
            return false;
        }
    }

    private void audit(String action, String message) {
        try {
            SysLog entry = new SysLog();
            entry.setLogType("SYSTEM");
            entry.setLogLevel("WARN");
            entry.setModule("log");
            entry.setAction(LogSanitizer.truncate(action, 100));
            entry.setMethod("INTERNAL");
            entry.setUri("internal://log-alert");
            ObjectNode params = objectMapper.createObjectNode();
            params.put("message", LogSanitizer.truncate(message, 1000));
            entry.setParams(objectMapper.writeValueAsString(params));
            entry.setHttpStatus(200);
            entry.setResultCode(0);
            entry.setSuccess(1);
            logService.record(entry);
        } catch (Exception e) {
            log.warn("写日志告警审计记录失败（action={}）", action, e);
        }
    }
}
