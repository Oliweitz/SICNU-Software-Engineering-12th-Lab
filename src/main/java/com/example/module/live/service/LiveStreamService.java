package com.example.module.live.service;

import com.example.common.BizException;
import com.example.common.ResultCode;
import com.example.common.storage.StorageService;
import com.example.module.live.config.LiveProperties;
import com.example.module.live.dto.LiveStreamVO;
import com.example.module.live.support.LivePushToken;
import com.example.module.live.support.LiveUrls;
import com.example.module.live.support.SrsStatusClient;
import com.example.module.trial.dto.TrialDetailVO;
import com.example.module.trial.dto.TrialMediaFile;
import com.example.module.trial.entity.Trial;
import com.example.module.trial.mapper.TrialMapper;
import com.example.module.trial.service.TrialService;
import com.example.security.LoginUser;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * 直播 / 观摩服务（题目需求 3.3）
 *
 * <p>职责：**鉴权**（复用试讲详情接口的可见性规则：本人 / 带班教师 / 管理员）、**拼地址**（推流地址带 HMAC 临时令牌，只返回给试讲本人）与**直播状态 / 录制回放**。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LiveStreamService {

    /*
     * 代码导读（直播观摩）：
     * - 页面入口：ReportDetail.vue 的直播面板；接口在 LiveController；权限复用 trialService.detail；
     * - 未部署时返回 available=false，报告的回放与教师点评不受影响；
     * - 已部署时返回 HLS 观看地址、SRS 实时状态、观看页/录制回放地址；
     * - 只有试讲本人能拿到带时效 HMAC 令牌的 RTMP/WHIP 推流地址，其他可见用户只看到观看地址；
     * - loadRecording() 读取 SRS DVR 归档时仍先调 trialService.detail 做可见性校验。
     */
    private final TrialService trialService;

    private final LiveProperties properties;

    private final TrialMapper trialMapper;

    private final StorageService storageService;

    private final SrsStatusClient srsStatusClient;

    /**
     * 查询某次试讲的直播信息
     *
     * @param trialId 试讲 id
     * @param current 当前用户
     * @return 直播信息；未部署时 {@code available=false} 并给出兜底提示
     */
    public LiveStreamVO stream(Long trialId, LoginUser current) {
        // 复用试讲详情的权限校验：无权查看会直接抛 403，这里不需要重复实现可见性规则
        TrialDetailVO trialDetail = trialService.getDetail(trialId, current);
        Long studentId =
                trialDetail.getTrial() == null ? null : trialDetail.getTrial().getStudentId();

        if (!LiveUrls.configured(properties)) {
            return LiveStreamVO.unavailable(trialId);
        }
        boolean owner = Objects.equals(studentId, current.getId());
        boolean streaming =
                srsStatusClient.isStreaming(
                        LiveUrls.rtmpApp(properties), LiveUrls.streamName(trialId));
        Trial trial = trialMapper.selectById(trialId);
        String recordingUrl =
                trial != null && StringUtils.hasText(trial.getLiveRecordingPath())
                        ? "/api/v1/trials/" + trialId + "/live-recording"
                        : null;

        String tokenQuery = tokenQuery(trialId);
        String rtmpPushUrl = null;
        String whipUrl = null;
        if (owner) {
            String base = LiveUrls.rtmpPushUrl(properties, trialId);
            rtmpPushUrl = tokenQuery == null ? base : base + "?" + tokenQuery;
            whipUrl = LiveUrls.whipUrl(properties, trialId, tokenQuery);
        }
        String watchUrl = LiveUrls.watchUrl(properties, trialId);
        String note =
                owner
                        ? (streaming
                                ? "直播进行中，教师端可实时观摩；下播后会自动归档回放"
                                : "可在虚拟课堂一键开播，或用 OBS/ffmpeg 推流到该地址；推流后教师端可实时观摩")
                        : (streaming ? "学生正在直播，可直接观看；若播放卡顿请改用回放与文字点评" : "等待学生推流；若无法播放，请改用回放与文字点评");
        log.debug("返回试讲直播地址：trialId={}, owner={}, streaming={}", trialId, owner, streaming);
        return new LiveStreamVO(
                trialId,
                true,
                LiveUrls.hlsUrl(properties, trialId),
                rtmpPushUrl,
                whipUrl,
                watchUrl,
                note,
                streaming,
                recordingUrl);
    }

    /**
     * 加载直播录制回放文件（权限同试讲详情）
     *
     * @return 物理路径 + Content-Type + 下载文件名
     */
    public TrialMediaFile loadRecording(Long trialId, LoginUser current) {
        trialService.getDetail(trialId, current);
        Trial trial = trialMapper.selectById(trialId);
        if (trial == null || !StringUtils.hasText(trial.getLiveRecordingPath())) {
            throw new BizException(ResultCode.NOT_FOUND, "该试讲还没有直播回放");
        }
        Path path = storageService.locate(trial.getLiveRecordingPath());
        String extension = extensionOf(trial.getLiveRecordingPath());
        String contentType =
                switch (extension) {
                    case "mp4" -> "video/mp4";
                    case "webm" -> "video/webm";
                    case "flv" -> "video/x-flv";
                    default -> "application/octet-stream";
                };
        return new TrialMediaFile(path, contentType, "trial-" + trialId + "-live." + extension);
    }

    /** 推流令牌查询串（RTMP 推流地址与 WHIP 地址共用）；未配置密钥时返回 null（不签名） */
    private String tokenQuery(Long trialId) {
        if (!StringUtils.hasText(properties.getPushTokenSecret())) {
            return null;
        }
        long expiresAt = Instant.now().plus(properties.getPushTokenTtl()).getEpochSecond();
        return LivePushToken.query(properties.getPushTokenSecret(), trialId, expiresAt);
    }

    private static String extensionOf(String path) {
        int slash = path.lastIndexOf('/');
        int dot = path.lastIndexOf('.');
        return dot > slash ? path.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
    }
}
