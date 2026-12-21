package com.example.module.live.service;

import com.example.common.storage.MediaUploadPolicy;
import com.example.common.storage.PathSecurity;
import com.example.common.storage.StorageService;
import com.example.module.live.config.LiveProperties;
import com.example.module.live.support.LivePushToken;
import com.example.module.trial.entity.Trial;
import com.example.module.trial.mapper.TrialMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * SRS http_hooks 回调处理（推流鉴权、下播记录、DVR 录制归档）
 *
 * <p>回调地址见 {@code deploy/srs/srs.conf}：{@code /api/v1/live/hooks/on_publish | on_unpublish |
 * on_dvr}。
 *
 * <ul>
 *   <li>{@code on_publish}：校验学生推流地址里的 HMAC 令牌（{@link LivePushToken}）与试讲是否存在，不通过则拒绝推流
 *   <li>{@code on_unpublish}：仅记录日志
 *   <li>{@code on_dvr}：推流结束后把 SRS 录制的 MP4 归档进 {@link StorageService}，写回 {@code
 *       trial.live_recording_path}， 报告页即可回放
 * </ul>
 *
 * <p>回调失败不得影响 SRS 正常收流：除 {@code on_publish} 的鉴权拒绝外，归档异常只记日志并返回成功码。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LiveHookService {

    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyy-MM");

    private static final Set<String> RECORDING_EXTENSIONS = Set.of("mp4", "flv");

    private final LiveProperties properties;

    private final TrialMapper trialMapper;

    private final StorageService storageService;

    private final ObjectMapper objectMapper;

    /**
     * 回调结果（SRS 约定：HTTP 200 + {@code {"code":0}} 表示成功，非 0 表示拒绝）
     *
     * @param code 0 成功；非 0 拒绝 / 失败
     * @param message 失败原因（成功时为 null）
     */
    public record HookResult(int code, String message) {

        public static HookResult ok() {
            return new HookResult(0, null);
        }

        public static HookResult reject(String message) {
            return new HookResult(403, message);
        }
    }

    /** 推流鉴权：校验 token、流名与试讲存在性 */
    public HookResult onPublish(String body) {
        JsonNode root = read(body);
        if (root == null) {
            return HookResult.reject("invalid body");
        }
        String stream = root.path("stream").asText("");
        String param = root.path("param").asText("");
        Long trialId = LivePushToken.parseTrialId(stream);
        if (trialId == null || !authorized(trialId, param)) {
            log.warn("直播推流鉴权失败：stream={}, ip={}", stream, root.path("ip").asText(""));
            return HookResult.reject("invalid stream or token");
        }
        if (trialMapper.selectById(trialId) == null) {
            log.warn("直播推流鉴权失败：试讲不存在 trialId={}", trialId);
            return HookResult.reject("trial not found");
        }
        log.info(
                "直播推流鉴权通过：trialId={}, app={}, ip={}",
                trialId,
                root.path("app").asText("live"),
                root.path("ip").asText(""));
        return HookResult.ok();
    }

    /** 下播回调：只记日志 */
    public HookResult onUnpublish(String body) {
        JsonNode root = read(body);
        String stream = root == null ? "" : root.path("stream").asText("");
        log.info("直播推流结束：stream={}, ip={}", stream, root == null ? "" : root.path("ip").asText(""));
        return HookResult.ok();
    }

    /** 录制完成回调：把 SRS DVR 文件归档进存储并关联到试讲 */
    public HookResult onDvr(String body) {
        JsonNode root = read(body);
        if (root == null) {
            return HookResult.ok();
        }
        String stream = root.path("stream").asText("");
        String param = root.path("param").asText("");
        Long trialId = LivePushToken.parseTrialId(stream);
        if (trialId == null || !authorized(trialId, param)) {
            log.warn("直播录制归档忽略：推流鉴权不通过 stream={}", stream);
            return HookResult.ok();
        }
        archive(root, trialId);
        return HookResult.ok();
    }

    /** 校验 SRS 回调 param 中的推流令牌（密钥未配置时 fail closed） */
    boolean authorized(long trialId, String param) {
        if (properties == null || !StringUtils.hasText(properties.getPushTokenSecret())) {
            return false;
        }
        return LivePushToken.verify(
                properties.getPushTokenSecret(), trialId, param, Instant.now().getEpochSecond());
    }

    /**
     * 归档 SRS 录制文件：{@code <recordingsDir>/<app>/<file>} → 存储 {@code
     * live-recordings/<yyyy-MM>/trial-<id>-<ts>.<ext>}
     *
     * <p>文件名由服务端生成，不使用 SRS 回调里的任意路径；源文件必须是 recordingsDir 内的常规文件。
     */
    void archive(JsonNode root, Long trialId) {
        try {
            String app = sanitizeApp(root.path("app").asText("live"));
            String file = root.path("file").asText("");
            if (!StringUtils.hasText(file)) {
                log.warn("直播录制归档跳过：回调缺少 file 字段 trialId={}", trialId);
                return;
            }
            // 只取最后一段文件名（不把回调里的任意路径交给 Paths.get），再经白名单正则校验
            String normalizedFile = file.replace('\\', '/');
            int slash = normalizedFile.lastIndexOf('/');
            String fileName = slash >= 0 ? normalizedFile.substring(slash + 1) : normalizedFile;
            if (!fileName.matches("[A-Za-z0-9._-]{1,120}")) {
                log.warn("直播录制归档跳过：非法文件名 {}", fileName);
                return;
            }
            String extension = MediaUploadPolicy.extensionOf(fileName);
            if (!RECORDING_EXTENSIONS.contains(extension)) {
                log.warn("直播录制归档跳过：不支持的格式 {}", fileName);
                return;
            }
            Path recordingsRoot =
                    Paths.get(properties.getRecordingsDir()).toAbsolutePath().normalize();
            Path source = recordingsRoot.resolve(app).resolve(fileName).normalize();
            if (!PathSecurity.isWithin(recordingsRoot, source)) {
                log.warn("直播录制归档跳过：路径越界 {}", file);
                return;
            }
            if (!Files.isRegularFile(source)) {
                log.warn("直播录制归档跳过：未找到录制文件 {}", source);
                return;
            }
            String relative =
                    "live-recordings/"
                            + YearMonth.now().format(MONTH)
                            + "/trial-"
                            + trialId
                            + "-"
                            + System.currentTimeMillis()
                            + "."
                            + extension;
            storageService.saveFile(relative, source);
            Trial trial = trialMapper.selectById(trialId);
            if (trial == null) {
                log.warn("直播录制归档跳过：试讲不存在 trialId={}", trialId);
                return;
            }
            trial.setLiveRecordingPath(relative);
            trialMapper.updateById(trial);
            deleteQuietly(source);
            log.info("直播录制已归档：trialId={}, path={}", trialId, relative);
        } catch (Exception e) {
            log.warn("直播录制归档失败：trialId={}, error={}", trialId, e.getMessage());
        }
    }

    private void deleteQuietly(Path source) {
        try {
            Files.deleteIfExists(source);
        } catch (IOException e) {
            log.debug("删除 SRS 录制源文件失败：{}", e.getMessage());
        }
    }

    private String sanitizeApp(String app) {
        return app != null && app.matches("[A-Za-z0-9_-]{1,40}") ? app : "live";
    }

    private JsonNode read(String body) {
        if (!StringUtils.hasText(body)) {
            return null;
        }
        try {
            JsonNode node = objectMapper.readTree(body);
            return node != null && node.isObject() ? node : null;
        } catch (Exception e) {
            log.warn("解析 SRS 回调 JSON 失败：{}", e.getMessage());
            return null;
        }
    }
}
