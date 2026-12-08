package com.example.module.evaluate.impl;

import com.example.module.evaluate.Dimension;
import com.example.module.evaluate.DimensionScore;
import com.example.module.evaluate.EvaluationResult;
import com.example.module.evaluate.Evaluator;
import com.example.module.evaluate.IssueItem;
import com.example.module.evaluate.IssueLevel;
import com.example.module.evaluate.TrialContext;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * 普通话 / 语音表达评测器（迭代 4）：基于本地 SenseVoice 转写结果与试讲稿比对字错率（CER）
 *
 * <p>流程：试讲音频 → {@code AsrClient} 转写 → 识别文本与试讲稿归一化后计算 CER → 规则换算为教学表达维度的普通话分。
 *
 * <p>本评测器**只贡献 expression 维度的一部分**（权重 40），与 {@code RuleEvaluator} 的文本部分（权重 60）加权合并； 未上传音频、ASR
 * 服务不可用或转写为空时返回空结果，引擎自动按剩余权重归一化，教学表达退回纯文本分， **核心闭环不受影响**。
 */
@Component
public class AsrEvaluator implements Evaluator {

    /** 教学表达维度内普通话分所占的贡献权重（其余 60 由 RuleEvaluator 的文本分承担） */
    private static final int EXPRESSION_WEIGHT = 40;

    @Override
    public Map<Dimension, Integer> contributions() {
        return Map.of(Dimension.EXPRESSION, EXPRESSION_WEIGHT);
    }

    @Override
    public EvaluationResult evaluate(TrialContext ctx) {
        String transcript = ctx == null ? null : ctx.getAsrTranscript();
        if (transcript == null || transcript.isBlank()) {
            // 无语音识别结果：不产出该维度分，由引擎按剩余权重归一化
            return EvaluationResult.empty();
        }
        String reference = normalize(ctx.getScriptText());
        if (reference.isEmpty()) {
            return EvaluationResult.empty();
        }
        String hypothesis = normalize(transcript);
        double cer = characterErrorRate(reference, hypothesis);
        double score = scoreOfCer(cer);

        EvaluationResult.EvaluationResultBuilder builder =
                EvaluationResult.builder()
                        .totalScore(0)
                        .dimensions(
                                List.of(
                                        DimensionScore.builder()
                                                .key(Dimension.EXPRESSION.getKey())
                                                .name(Dimension.EXPRESSION.getName())
                                                .score(score)
                                                .weight(0)
                                                .build()))
                        .issues(new java.util.ArrayList<>());
        if (cer > 0.35) {
            builder.issues(
                    List.of(
                            IssueItem.builder()
                                    .dimension(Dimension.EXPRESSION.getKey())
                                    .level(cer > 0.6 ? IssueLevel.ERROR : IssueLevel.WARN)
                                    .title("语音表达与试讲稿差异较大")
                                    .detail(
                                            String.format(
                                                    "语音识别字错率约 %.1f%%，识别文本与试讲稿内容偏差较大", cer * 100))
                                    .suggestion("注意发音清晰、语速平稳，尽量按试讲稿组织语言；若为即兴表达，可先完善试讲稿再录音。")
                                    .build()));
        }
        return builder.build();
    }

    /**
     * 计算字错率（CER）：编辑距离 ÷ 试讲稿长度，结果范围 [0, +∞)
     *
     * <p>识别文本比试讲稿长时 CER 可能大于 1，评分侧会做上限处理。
     */
    public static double characterErrorRate(String reference, String hypothesis) {
        if (reference == null || reference.isEmpty()) {
            return hypothesis == null || hypothesis.isEmpty() ? 0 : 1;
        }
        String ref = reference;
        String hyp = hypothesis == null ? "" : hypothesis;
        int[] previous = new int[hyp.length() + 1];
        int[] current = new int[hyp.length() + 1];
        for (int j = 0; j <= hyp.length(); j++) {
            previous[j] = j;
        }
        for (int i = 1; i <= ref.length(); i++) {
            current[0] = i;
            for (int j = 1; j <= hyp.length(); j++) {
                int cost = ref.charAt(i - 1) == hyp.charAt(j - 1) ? 0 : 1;
                current[j] =
                        Math.min(
                                Math.min(current[j - 1] + 1, previous[j] + 1),
                                previous[j - 1] + cost);
            }
            int[] swap = previous;
            previous = current;
            current = swap;
        }
        return (double) previous[hyp.length()] / ref.length();
    }

    /** CER → 普通话分（分段映射，越接近试讲稿得分越高） */
    static double scoreOfCer(double cer) {
        if (cer <= 0.15) {
            return 100;
        }
        if (cer <= 0.30) {
            return 90;
        }
        if (cer <= 0.45) {
            return 80;
        }
        if (cer <= 0.60) {
            return 70;
        }
        if (cer <= 0.75) {
            return 60;
        }
        return 50;
    }

    /** 归一化：去掉 [环节] 标记、空白与标点，只保留文字与数字，降低格式差异对 CER 的干扰 */
    public static String normalize(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder builder = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isLetterOrDigit(c)) {
                builder.append(c);
            }
        }
        return builder.toString();
    }
}
