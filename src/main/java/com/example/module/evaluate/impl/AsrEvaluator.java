package com.example.module.evaluate.impl;

import com.example.module.asr.config.AsrProperties;
import com.example.module.evaluate.Dimension;
import com.example.module.evaluate.DimensionScore;
import com.example.module.evaluate.EvaluationResult;
import com.example.module.evaluate.Evaluator;
import com.example.module.evaluate.IssueItem;
import com.example.module.evaluate.IssueLevel;
import com.example.module.evaluate.TrialContext;
import com.example.module.evaluate.support.CerCalculator;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 普通话评测器：消费异步 ASR 任务的转写结果 → 与试讲稿比对**字错率（CER）** → 教学表达维度的普通话分
 *
 * <p>与 {@code RuleEvaluator} 在「教学表达」维度上**共同贡献**：本评测器权重 40，规则文本分权重 60， 由 {@code EvaluationEngine}
 * 加权合并（技术方案 §6.2）。因此未上传音频时本评测器返回 {@code null}，引擎按剩余权重自动归一化， 教学表达退回纯文本分——**核心闭环不受影响**。
 *
 * <p>本类不读取文件、不调用 sidecar，避免规则、板书或姿态重评测被慢 ASR 阻塞。任务等待、执行失败或转写为空时， 只写入 asrNote 并不产出普通话分，绝不让评测整体失败。
 *
 * <p>打分口径：CER ≤ 3% 优秀（95 分），≤ 5% 良好（90），≤ 10% 合格（82），≤ 15% 待提高（74）， ≤ 25% 偏低（65），其余 55 分；阈值取自技术方案
 * §6.4「CER ≤ 3% 为优秀」并向下补齐档位。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AsrEvaluator implements Evaluator {

    /*
     * 代码导读（普通话评测）：
     * - 语音识别已拆成异步任务，本类只消费 TrialContext 中由 AsrContextBinder 绑定的转写文本与耗时；
     * - 没有音频、转写为空、任务仍在等待/执行、失败或参考文本过短时，走 skipped() 不产出普通话分；
     * - 有效时计算 CER（编辑距离 / 参考文本长度），按 3%/5%/10%/15%/25% 分档；
     * - 本类只向教学表达 EXPRESSION 维度贡献 40 权重，RuleEvaluator 贡献其余 60，最终由引擎加权；
     * - 失败路径只写 asrNote 并记 WARN，不让整个评测报告失败。
     */
    /** 教学表达维度内普通话分所占的贡献权重（其余 60 由 RuleEvaluator 的文本分承担） */
    private static final int EXPRESSION_WEIGHT = 40;

    /** 超过该字错率时给出「普通话字音偏差」问题项 */
    private static final double ISSUE_CER_THRESHOLD = 0.10;

    /** 试讲稿归一化后短于该字数时认为参考不足，不产出普通话分（避免分母过小导致 CER 剧烈波动） */
    private static final int MIN_REFERENCE_LENGTH = 20;

    private final AsrProperties asrProperties;

    @Override
    public Map<Dimension, Integer> contributions() {
        return Map.of(Dimension.EXPRESSION, EXPRESSION_WEIGHT);
    }

    @Override
    public EvaluationResult evaluate(TrialContext ctx) {
        if (!asrProperties.isEnabled()) {
            return null;
        }
        if (ctx == null || !StringUtils.hasText(ctx.getAudioPath())) {
            // 未上传试讲音频：不产出普通话分，教学表达退回纯文本规则分
            return null;
        }
        String normalizedScript = CerCalculator.normalize(ctx.getScriptText());
        if (normalizedScript.length() < MIN_REFERENCE_LENGTH) {
            log.warn(
                    "试讲稿有效字数过少（{} 字），跳过普通话评测：taskId={}",
                    normalizedScript.length(),
                    ctx.getTaskId());
            return skipped("试讲稿有效字数不足 " + MIN_REFERENCE_LENGTH + " 字，本次未产出普通话分");
        }
        String recognized = ctx.getAsrTranscript();
        if (!StringUtils.hasText(recognized)) {
            return skipped(missingTranscriptNote(ctx));
        }

        double cer = CerCalculator.cer(ctx.getScriptText(), recognized);
        int score = scoreOfCer(cer);

        List<DimensionScore> dimensions = new ArrayList<>();
        dimensions.add(
                DimensionScore.builder()
                        .key(Dimension.EXPRESSION.getKey())
                        .name(Dimension.EXPRESSION.getName())
                        .score(score)
                        .build());

        List<IssueItem> issues = new ArrayList<>();
        if (cer > ISSUE_CER_THRESHOLD) {
            issues.add(
                    IssueItem.builder()
                            .dimension(Dimension.EXPRESSION.getKey())
                            .level(IssueLevel.WARN)
                            .title("普通话字音偏差偏多")
                            .detail(
                                    String.format(
                                            "语音识别与试讲稿字错率 %.1f%%（参考 %d 字），识别文本：%s",
                                            cer * 100,
                                            normalizedScript.length(),
                                            abbreviate(recognized)))
                            .suggestion("建议放慢语速、把易错字单独拆读；重点检查平翘舌、前后鼻音与多音字，" + "可选用「入门：跟读训练」模式反复练习。")
                            .build());
        }

        log.info(
                "普通话评测完成：taskId={}, 字错率={}, 得分={}, 音频={}s, 推理={}s",
                ctx.getTaskId(),
                String.format("%.3f", cer),
                score,
                ctx.getAsrAudioSeconds(),
                ctx.getAsrInferenceSeconds());

        Map<String, Object> mediaAnalysis = new LinkedHashMap<>();
        mediaAnalysis.put("asrText", recognized);
        mediaAnalysis.put("cer", Math.round(cer * 10000) / 10000.0);
        mediaAnalysis.put("audioSeconds", ctx.getAsrAudioSeconds());
        mediaAnalysis.put("inferenceSeconds", ctx.getAsrInferenceSeconds());
        mediaAnalysis.put(
                "language",
                ctx.getAsrLanguage() == null ? asrProperties.getLanguage() : ctx.getAsrLanguage());

        return EvaluationResult.builder()
                .dimensions(dimensions)
                .issues(issues)
                .evaluators(List.of(code()))
                .mediaAnalysis(mediaAnalysis)
                .build();
    }

    /**
     * 字错率 → 普通话分（档位与阈值见类注释）
     *
     * @param cer 字错率（0~1）
     * @return 0~100 的整数分
     */
    public static int scoreOfCer(double cer) {
        if (cer <= 0.03) {
            return 95;
        }
        if (cer <= 0.05) {
            return 90;
        }
        if (cer <= 0.10) {
            return 82;
        }
        if (cer <= 0.15) {
            return 74;
        }
        if (cer <= 0.25) {
            return 65;
        }
        return 55;
    }

    private static String abbreviate(String text) {
        return text.length() <= 80 ? text : text.substring(0, 80) + "…";
    }

    /** 语音识别未参与评测时返回空维度 + 说明，写入 media_analysis_json.asrNote 供报告页提示 */
    private static EvaluationResult skipped(String note) {
        return EvaluationResult.builder()
                .totalScore(0)
                .dimensions(List.of())
                .issues(List.of())
                .evaluators(List.of())
                .mediaAnalysis(Map.of("asrNote", note))
                .build();
    }

    /** 没有可用转写文本时，把任务状态转换成报告页可理解的说明。 */
    private static String missingTranscriptNote(TrialContext ctx) {
        if (AsrTaskStatus.PENDING.equals(ctx.getAsrTaskStatus())) {
            return "语音识别任务正在等待处理，完成后会自动更新报告";
        }
        if (AsrTaskStatus.RUNNING.equals(ctx.getAsrTaskStatus())) {
            return "语音识别正在后台处理，完成后会自动更新报告";
        }
        if (AsrTaskStatus.FAILED.equals(ctx.getAsrTaskStatus())) {
            return StringUtils.hasText(ctx.getAsrError())
                    ? "语音识别失败：" + ctx.getAsrError()
                    : "语音识别失败，可重新发起识别";
        }
        if (AsrTaskStatus.SUCCEEDED.equals(ctx.getAsrTaskStatus())) {
            return "未识别到有效语音，本次未产出普通话分";
        }
        return "尚未开始语音识别，可发起识别后自动更新报告";
    }

    /** 避免 evaluate 模块依赖任务实体，仅复用稳定的状态码。 */
    private static final class AsrTaskStatus {
        private static final String PENDING = "PENDING";
        private static final String RUNNING = "RUNNING";
        private static final String SUCCEEDED = "SUCCEEDED";
        private static final String FAILED = "FAILED";
    }
}
