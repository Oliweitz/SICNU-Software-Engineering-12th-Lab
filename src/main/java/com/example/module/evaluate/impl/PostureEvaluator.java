package com.example.module.evaluate.impl;

import com.example.common.BizException;
import com.example.module.evaluate.Dimension;
import com.example.module.evaluate.DimensionScore;
import com.example.module.evaluate.EvaluationResult;
import com.example.module.evaluate.Evaluator;
import com.example.module.evaluate.IssueItem;
import com.example.module.evaluate.IssueLevel;
import com.example.module.evaluate.TrialContext;
import com.example.module.evaluate.config.PostureProperties;
import com.example.module.evaluate.support.MediaFileLocator;
import com.example.module.evaluate.support.PoseEstimationClient;
import com.example.module.evaluate.support.PoseFrame;
import com.example.module.evaluate.support.PostureMetrics;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 教姿教态评测器（迭代 5）：人体关键点 → 直立度 / 走动幅度 / 手势活跃度 / 朝向 → 教姿教态维度分
 *
 * <p>数据链路（技术方案 §6.4）：
 *
 * <pre>
 * trial.video_path → MediaFileLocator → PoseEstimationClient（本地 MediaPipe / 云端人体分析）
 *                  → PostureMetrics（纯算法）→ DimensionScore(posture) + 改进建议
 * </pre>
 *
 * <p><b>降级策略</b>：未启用（{@code app.posture.enabled=false}）、未上传视频、未配置关键点服务、 识别超时或返回空结果时，本评测器返回 {@code
 * null}，姿态维度不参与加权——引擎按剩余权重自动归一化，**不会把「没测」记成 0 分**。
 *
 * <p>本评测器独占 posture 维度（权重 100）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PostureEvaluator implements Evaluator {

    private final PostureProperties properties;

    private final MediaFileLocator mediaFileLocator;

    private final ObjectProvider<PoseEstimationClient> poseEstimationClient;

    @Override
    public Map<Dimension, Integer> contributions() {
        return Map.of(Dimension.POSTURE, 100);
    }

    @Override
    public EvaluationResult evaluate(TrialContext ctx) {
        if (!properties.isEnabled()) {
            return null;
        }
        if (ctx == null || !StringUtils.hasText(ctx.getVideoPath())) {
            // 未上传视频：教姿教态无数据来源
            return null;
        }
        PoseEstimationClient client = poseEstimationClient.getIfAvailable();
        if (client == null || !client.available()) {
            log.debug("未配置人体关键点识别服务，姿态维度本次不参与评测：taskId={}", ctx.getTaskId());
            return null;
        }
        Path video;
        try {
            video = mediaFileLocator.locate(ctx.getVideoPath());
        } catch (BizException e) {
            log.warn("定位试讲视频失败，跳过姿态评测：videoPath={}, reason={}", ctx.getVideoPath(), e.getMessage());
            return null;
        }
        List<PoseFrame> frames;
        try {
            frames = client.analyze(video);
        } catch (Exception e) {
            log.warn("人体关键点识别失败，姿态维度本次不参与评测：taskId={}, reason={}", ctx.getTaskId(), e.getMessage());
            return null;
        }
        Optional<PostureMetrics.Result> metrics = PostureMetrics.evaluate(frames);
        if (metrics.isEmpty()) {
            log.info(
                    "关键点数据不足（{} 帧），姿态维度本次不参与评测：taskId={}",
                    frames == null ? 0 : frames.size(),
                    ctx.getTaskId());
            return null;
        }

        PostureMetrics.Result result = metrics.get();
        List<IssueItem> issues = new ArrayList<>();
        for (String finding : result.findings()) {
            issues.add(
                    IssueItem.builder()
                            .dimension(Dimension.POSTURE.getKey())
                            .level(IssueLevel.WARN)
                            .title("教姿教态可改进")
                            .detail(finding)
                            .suggestion("对照示范视频练习：站姿居中、手势配合讲解节奏、讲解时面向学生。")
                            .build());
        }
        log.info(
                "教姿教态评测完成：taskId={}, upright={}, walking={}, gesture={}, facing={}, score={}",
                ctx.getTaskId(),
                result.upright(),
                result.walking(),
                result.gesture(),
                result.facing(),
                result.score());

        return EvaluationResult.builder()
                .dimensions(
                        List.of(
                                DimensionScore.builder()
                                        .key(Dimension.POSTURE.getKey())
                                        .name(Dimension.POSTURE.getName())
                                        .score(result.score())
                                        .build()))
                .issues(issues)
                .evaluators(List.of(code()))
                .mediaAnalysis(
                        Map.of(
                                "posture",
                                Map.of(
                                        "upright", result.upright(),
                                        "walking", result.walking(),
                                        "gesture", result.gesture(),
                                        "facing", result.facing(),
                                        "frames", frames.size())))
                .build();
    }
}
