package com.example.module.live.service;

import com.example.module.live.config.LiveProperties;
import com.example.module.live.dto.LiveStreamVO;
import com.example.module.live.support.LiveUrls;
import com.example.module.trial.dto.TrialDetailVO;
import com.example.module.trial.service.TrialService;
import com.example.security.LoginUser;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 直播 / 观摩服务（题目需求 3.3）
 *
 * <p>只做两件事：**鉴权**（复用试讲详情接口的可见性规则：本人 / 带班教师 / 管理员）与**拼地址**。 推流地址只返回给试讲本人（学生），教师拿到的是 HLS
 * 观看地址，避免学生把推流地址转给别人冒用。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LiveStreamService {

    private final TrialService trialService;

    private final LiveProperties properties;

    /**
     * 查询某次试讲的直播信息
     *
     * @param trialId 试讲 id
     * @param current 当前用户
     * @return 直播信息；未部署时 {@code available=false} 并给出兜底提示
     */
    public LiveStreamVO stream(Long trialId, LoginUser current) {
        // 复用试讲详情的权限校验：无权查看会直接抛 403，这里不需要重复实现可见性规则
        TrialDetailVO detail = trialService.detail(trialId, current);
        Long studentId = detail.getTrial() == null ? null : detail.getTrial().getStudentId();

        if (!LiveUrls.configured(properties)) {
            return LiveStreamVO.unavailable(trialId);
        }
        boolean owner = Objects.equals(studentId, current.getId());
        String rtmpPushUrl = owner ? LiveUrls.rtmpPushUrl(properties, trialId) : null;
        log.debug("返回试讲直播地址：trialId={}, owner={}", trialId, owner);
        return new LiveStreamVO(
                trialId,
                true,
                LiveUrls.hlsUrl(properties, trialId),
                rtmpPushUrl,
                owner
                        ? "可用 OBS/ffmpeg 推流到该地址，教师端可实时观摩；未推流时请使用回放或文字点评"
                        : "教师端观看地址（HLS）；若无法播放，请改用回放与文字点评");
    }
}
