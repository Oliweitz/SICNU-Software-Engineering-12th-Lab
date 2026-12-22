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
 * 教姿教态评测器（迭代 5）：优先使用人体关键点客观分析，缺失时回退自评量表
 *
 * <p>数据链路（技术方案 §6.4）：
 *
 * <pre>
 * trial.video_path → MediaFileLocator → PoseEstimationClient（本地 MediaPipe / 云端人体分析）
 *                  → PostureMetrics（纯算法）→ DimensionScore(posture) + 改进建议
 * </pre>
 *
 * <p><b>降级策略</b>：未启用关键点分析（{@code app.posture.enabled=false}）、未上传视频、未配置关键点服务、
 * 识别超时或返回空结果时，回退到学生提交时录入的自评量表 {@code selfAssessment.posture}（1~5 折算为 50~100）；
 * 自评也未填写时返回空结果，姿态维度不参与加权——引擎按剩余权重自动归一化，**不会把「没测」记成 0 分**。
 *
 * <p>本评测器独占 posture 维度（权重 100）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PostureEvaluator implements Evaluator {

    /*
     * 代码导读（教姿教态）：
     * - 优先级：TrialContext.poseFrames（浏览器 MediaPipe 抽帧）→ 外部 PoseEstimationClient → 自评量表；
     * - 客观路径由 PostureMetrics 计算直立度、走动、手势、朝向；本类只负责映射分值与生成建议；
     * - 未上传视频、服务未启用、帧数不足、客户端不可用时，会进入自评回退；
     * - 自评 1~5 折算为 50~100；自评也没有时返回 empty，由 EvaluationEngine 不纳入该维度，避免“未测=0 分”；
     * - 浏览器抽帧由 TrialServiceImpl.submitPostureFrames 落库，重评时经 buildContext 注入。
     */
    /** 教姿教态维度独占权重 */
    private static final int POSTURE_WEIGHT = 100;

    /** 自评量表中的教姿教态字段 */
    private static final String SELF_ASSESSMENT_KEY = "posture";

    private static final int MIN_RATING = 1;

    private static final int MAX_RATING = 5;

    private final PostureProperties properties;

    private final MediaFileLocator mediaFileLocator;

    private final ObjectProvider<PoseEstimationClient> poseEstimationClient;

    @Override
    public Map<Dimension, Integer> contributions() {
        return Map.of(Dimension.POSTURE, POSTURE_WEIGHT);
    }

    @Override
    public EvaluationResult evaluate(TrialContext ctx) {
        EvaluationResult objective = evaluateByPose(ctx);
        if (objective != null) {
            return objective;
        }
        // 视频姿态数据不可用：回退到自评量表（技术方案 §6.4 保底方案）
        return evaluateBySelfAssessment(ctx);
    }

    /** 视频关键点客观分析；无法产出时返回 {@code null}，由自评量表回退 */
    private EvaluationResult evaluateByPose(TrialContext ctx) {
        // 浏览器端 MediaPipe 已提取的视频关键点帧优先（不依赖外部关键点推理服务）
        if (ctx != null && ctx.getPoseFrames() != null && ctx.getPoseFrames().size() >= 2) {
            EvaluationResult fromBrowser = buildFromFrames(ctx, ctx.getPoseFrames());
            if (fromBrowser != null) {
                return fromBrowser;
            }
        }
        if (!properties.isEnabled()) {
            return null;
        }
        if (ctx == null || !StringUtils.hasText(ctx.getVideoPath())) {
            // 未上传视频：教姿教态无客观数据来源
            return null;
        }
        PoseEstimationClient client = poseEstimationClient.getIfAvailable();
        if (client == null || !client.available()) {
            log.debug("未配置人体关键点识别服务，改按自评量表折算：taskId={}", ctx.getTaskId());
            return null;
        }
        Path video;
        try {
            video = mediaFileLocator.locate(ctx.getVideoPath());
        } catch (BizException e) {
            log.warn(
                    "定位试讲视频失败，改按自评量表折算：videoPath={}, reason={}",
                    ctx.getVideoPath(),
                    e.getMessage());
            return null;
        }
        List<PoseFrame> frames;
        try {
            frames = client.analyze(video);
        } catch (Exception e) {
            log.warn("人体关键点识别失败，改按自评量表折算：taskId={}, reason={}", ctx.getTaskId(), e.getMessage());
            return null;
        }
        return buildFromFrames(ctx, frames);
    }

    /** 由关键点帧序列计算教姿教态维度分；帧数不足或指标为空时返回 {@code null}（由自评回退） */
    private EvaluationResult buildFromFrames(TrialContext ctx, List<PoseFrame> frames) {
        Optional<PostureMetrics.Result> metrics = PostureMetrics.evaluate(frames);
        if (metrics.isEmpty()) {
            log.info(
                    "关键点数据不足（{} 帧），改按自评量表折算：taskId={}",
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

    /** 自评量表回退：posture 1~5 折算为 50~100；未填写或越界时返回空结果 */
    private EvaluationResult evaluateBySelfAssessment(TrialContext ctx) {
        Map<String, Integer> selfAssessment = ctx == null ? null : ctx.getSelfAssessment();
        if (selfAssessment == null) {
            return EvaluationResult.empty();
        }
        Integer rating = selfAssessment.get(SELF_ASSESSMENT_KEY);
        if (rating == null || rating < MIN_RATING || rating > MAX_RATING) {
            // 无自评或取值越界：不产出该维度分，由引擎按未评测处理
            return EvaluationResult.empty();
        }
        log.info("视频姿态数据不可用，教姿教态按自评量表折算：taskId={}, rating={}", ctx.getTaskId(), rating);
        return EvaluationResult.builder()
                .totalScore(0)
                .dimensions(
                        List.of(
                                DimensionScore.builder()
                                        .key(Dimension.POSTURE.getKey())
                                        .name(Dimension.POSTURE.getName())
                                        .score(scoreOf(rating))
                                        .build()))
                .issues(
                        List.of(
                                IssueItem.builder()
                                        .dimension(Dimension.POSTURE.getKey())
                                        .level(IssueLevel.INFO)
                                        .title("教姿教态暂按自评折算")
                                        .detail("视频姿态分析不可用，当前使用自评量表 " + rating + "/5 折算")
                                        .suggestion("上传包含全身的试讲视频并启用姿态分析后，可获得站姿、走动与手势的客观分析。")
                                        .build()))
                .build();
    }

    /** 自评 1~5 折算为 50~100：1→50、2→62.5、3→75、4→87.5、5→100 */
    private static double scoreOf(int rating) {
        return 50 + (rating - MIN_RATING) * 12.5;
    }
}
