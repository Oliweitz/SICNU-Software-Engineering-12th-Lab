package com.example.module.evaluate.impl;

import com.example.common.BizException;
import com.example.common.storage.StorageService;
import com.example.module.evaluate.Dimension;
import com.example.module.evaluate.DimensionScore;
import com.example.module.evaluate.EvaluationResult;
import com.example.module.evaluate.Evaluator;
import com.example.module.evaluate.IssueItem;
import com.example.module.evaluate.IssueLevel;
import com.example.module.evaluate.TrialContext;
import com.example.module.evaluate.support.VolumeMetrics;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 音量评测器：读取试讲音频 → {@link VolumeMetrics} 计算响度/稳定性/削波/停顿 → 教学表达维度的音量分
 *
 * <p>与 {@code RuleEvaluator}（口头禅、语速）和 {@code AsrEvaluator}（普通话字错率）在「教学表达」维度上 <b>共同贡献</b>：本评测器权重
 * 20，规则文本 60、普通话 40，由 {@code EvaluationEngine} 加权合并后归一化为 文本 50% / 普通话 33% / 音量 17%。
 *
 * <p><b>降级策略</b>：未上传音频、音频不是 16bit PCM WAV（mp3 / m4a 等本服务不解码）、有效人声不足 0.5s 或读取失败时，回退到学生提交时录入的自评量表
 * {@code selfAssessment.volume}（1~5 折算为 50~100）； 自评也未填写时返回空结果，音量不参与本次加权——引擎按剩余权重自动归一化，<b>不会把「没测」记成
 * 0 分</b>。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class VolumeEvaluator implements Evaluator {

    /** 教学表达维度内音量分所占的贡献权重（规则文本 60 + 普通话 40 + 音量 20） */
    private static final int EXPRESSION_WEIGHT = 20;

    /** 自评量表中的音量字段 */
    private static final String SELF_ASSESSMENT_KEY = "volume";

    private static final int MIN_RATING = 1;

    private static final int MAX_RATING = 5;

    private final StorageService storageService;

    @Override
    public Map<Dimension, Integer> contributions() {
        return Map.of(Dimension.EXPRESSION, EXPRESSION_WEIGHT);
    }

    @Override
    public EvaluationResult evaluate(TrialContext ctx) {
        if (ctx == null) {
            return EvaluationResult.empty();
        }
        EvaluationResult objective = evaluateByAudio(ctx);
        if (objective != null) {
            return objective;
        }
        // 音频不可分析：回退到自评量表（技术方案 §6.4 保底方案）
        return evaluateBySelfAssessment(ctx);
    }

    /** 基于试讲音频的客观分析；无法产出时返回 {@code null}，由自评量表回退 */
    private EvaluationResult evaluateByAudio(TrialContext ctx) {
        if (!StringUtils.hasText(ctx.getAudioPath())) {
            return null;
        }
        byte[] audio;
        try {
            audio = storageService.read(ctx.getAudioPath());
        } catch (BizException e) {
            log.warn(
                    "读取试讲音频失败，音量改按自评量表折算：audioPath={}, reason={}",
                    ctx.getAudioPath(),
                    e.getMessage());
            return null;
        }
        Optional<VolumeMetrics.Result> metrics = VolumeMetrics.evaluate(audio);
        if (metrics.isEmpty()) {
            log.info("音频无法做音量分析（非 16bit PCM WAV 或有效人声不足），改按自评量表折算：taskId={}", ctx.getTaskId());
            return null;
        }

        VolumeMetrics.Result result = metrics.get();
        List<IssueItem> issues = new ArrayList<>();
        for (String finding : result.findings()) {
            issues.add(
                    IssueItem.builder()
                            .dimension(Dimension.EXPRESSION.getKey())
                            .level(IssueLevel.WARN)
                            .title("音量控制可改进")
                            .detail(finding)
                            .suggestion(
                                    "对照录音回放自测：教室场景把讲话响度保持在 -26~-12 dBFS，" + "与麦克风保持一拳距离，避免忽大忽小与爆音。")
                            .build());
        }
        log.info(
                "音量评测完成：taskId={}, 平均响度={}dBFS, 标准差={}dB, 静音占比={}, 削波占比={}, 得分={}",
                ctx.getTaskId(),
                round1(result.averageDb()),
                round1(result.stabilityDb()),
                round3(result.silenceRatio()),
                round3(result.clippingRatio()),
                result.score());

        return EvaluationResult.builder()
                .dimensions(
                        List.of(
                                DimensionScore.builder()
                                        .key(Dimension.EXPRESSION.getKey())
                                        .name(Dimension.EXPRESSION.getName())
                                        .score(result.score())
                                        .build()))
                .issues(issues)
                .evaluators(List.of(code()))
                .mediaAnalysis(
                        Map.of(
                                "volume",
                                Map.of(
                                        "averageDb", round1(result.averageDb()),
                                        "stabilityDb", round1(result.stabilityDb()),
                                        "silenceRatio", round3(result.silenceRatio()),
                                        "clippingRatio", round3(result.clippingRatio()),
                                        "score", result.score())))
                .build();
    }

    /** 自评量表回退：volume 1~5 折算为 50~100；未填写或越界时返回空结果 */
    private EvaluationResult evaluateBySelfAssessment(TrialContext ctx) {
        Map<String, Integer> selfAssessment = ctx.getSelfAssessment();
        if (selfAssessment == null) {
            return EvaluationResult.empty();
        }
        Integer rating = selfAssessment.get(SELF_ASSESSMENT_KEY);
        if (rating == null || rating < MIN_RATING || rating > MAX_RATING) {
            // 无自评或取值越界：不产出该维度分，由引擎按未评测处理
            return EvaluationResult.empty();
        }
        log.info("音频音量数据不可用，音量按自评量表折算：taskId={}, rating={}", ctx.getTaskId(), rating);
        return EvaluationResult.builder()
                .totalScore(0)
                .dimensions(
                        List.of(
                                DimensionScore.builder()
                                        .key(Dimension.EXPRESSION.getKey())
                                        .name(Dimension.EXPRESSION.getName())
                                        .score(scoreOf(rating))
                                        .build()))
                .issues(
                        List.of(
                                IssueItem.builder()
                                        .dimension(Dimension.EXPRESSION.getKey())
                                        .level(IssueLevel.INFO)
                                        .title("音量暂按自评折算")
                                        .detail("音频音量分析不可用，当前使用自评量表 " + rating + "/5 折算")
                                        .suggestion("上传 16bit PCM WAV 音频后，可获得响度、稳定性与爆音的客观分析。")
                                        .build()))
                .evaluators(List.of(code()))
                .build();
    }

    /** 自评 1~5 折算为 50~100：1→50、2→62.5、3→75、4→87.5、5→100 */
    private static double scoreOf(int rating) {
        return 50 + (rating - MIN_RATING) * 12.5;
    }

    private static double round1(double value) {
        return Math.round(value * 10) / 10.0;
    }

    private static double round3(double value) {
        return Math.round(value * 1000) / 1000.0;
    }
}
