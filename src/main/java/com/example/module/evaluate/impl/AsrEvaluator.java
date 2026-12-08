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
import java.util.regex.Pattern;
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

    /** 参与编辑距离计算的最大字符数：超长文本跳过 ASR 评分，避免 O(n×m) 拖慢提交接口 */
    private static final int MAX_COMPARE_CHARS = 5000;

    /** [板书] 及其后同行内容：板书通常不逐字朗读，不参与普通话比对 */
    private static final Pattern BOARD_PATTERN = Pattern.compile("\\[板书][^\\n]*");

    /** 其余 [环节] 标记，如 [导入] / [新授] / [练习] / [小结] / [作业] */
    private static final Pattern MARKER_PATTERN = Pattern.compile("\\[[^]]+]");

    /** 保留所有文字与数字（兼容中文/英文/日文/韩文），其余字符（标点、空白、标记残留）不参与比对 */
    private static final Pattern NON_SPEECH_PATTERN = Pattern.compile("[^\\p{L}\\p{N}]");

    @Override
    public Map<Dimension, Integer> contributions() {
        return Map.of(Dimension.EXPRESSION, EXPRESSION_WEIGHT);
    }

    @Override
    public EvaluationResult evaluate(TrialContext ctx) {
        String transcript = ctx == null ? null : ctx.getAsrTranscript();
        if (!isApplicable(ctx == null ? null : ctx.getScriptText(), transcript)) {
            // 无转写文本 / 空稿 / 超长文本：不产出该维度分，由引擎按剩余权重归一化
            return EvaluationResult.empty();
        }
        String reference = normalize(ctx.getScriptText());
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
     * 当前输入是否具备执行普通话评测的条件
     *
     * <p>试讲稿与转写文本归一化后都必须非空，且不超过编辑距离计算上限。
     *
     * @param scriptText 试讲稿原文
     * @param transcript ASR 转写文本
     * @return true 表示 {@link #evaluate} 会产出教学表达维度分
     */
    public static boolean isApplicable(String scriptText, String transcript) {
        if (transcript == null || transcript.isBlank()) {
            return false;
        }
        String reference = normalize(scriptText);
        String hypothesis = normalize(transcript);
        return !reference.isEmpty()
                && !hypothesis.isEmpty()
                && reference.length() <= MAX_COMPARE_CHARS
                && hypothesis.length() <= MAX_COMPARE_CHARS;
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

    /**
     * 归一化：去掉 [板书] 行、其余 [环节] 标记、空白与标点，只保留文字与数字
     *
     * <p>环节标记和板书内容通常不会逐字朗读，若留在参考稿中会造成 CER 虚高。
     */
    public static String normalize(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        String withoutBoard = BOARD_PATTERN.matcher(text).replaceAll("");
        String withoutMarker = MARKER_PATTERN.matcher(withoutBoard).replaceAll("");
        return NON_SPEECH_PATTERN.matcher(withoutMarker).replaceAll("");
    }
}
