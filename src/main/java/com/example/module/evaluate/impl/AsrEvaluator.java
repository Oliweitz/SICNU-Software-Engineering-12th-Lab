package com.example.module.evaluate.impl;

import com.example.common.BizException;
import com.example.common.storage.StorageService;
import com.example.module.asr.client.AsrClient;
import com.example.module.asr.config.AsrProperties;
import com.example.module.asr.dto.AsrTranscriptVO;
import com.example.module.evaluate.Dimension;
import com.example.module.evaluate.DimensionScore;
import com.example.module.evaluate.EvaluationResult;
import com.example.module.evaluate.Evaluator;
import com.example.module.evaluate.IssueItem;
import com.example.module.evaluate.IssueLevel;
import com.example.module.evaluate.TrialContext;
import com.example.module.evaluate.support.CerCalculator;
import com.example.module.evaluate.support.SentenceFeedbackAnalyzer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 普通话评测器：本地 SenseVoice 转写 → 与试讲稿比对**字错率（CER）** → 教学表达维度的普通话分
 *
 * <p>与 {@code RuleEvaluator} 在「教学表达」维度上**共同贡献**：本评测器权重 40，规则文本分权重 60， 由 {@code EvaluationEngine}
 * 加权合并（技术方案 §6.2）。因此未上传音频时本评测器返回 {@code null}，引擎按剩余权重自动归一化， 教学表达退回纯文本分——**核心闭环不受影响**。
 *
 * <p>保底策略（技术方案 §6.4）：ASR 未启用、sidecar 未启动、超时、音频格式不符或转写为空时，一律降级为「不产出该维度」， 只记 WARN 日志，绝不让评测整体失败。
 *
 * <p>打分口径：CER ≤ 3% 优秀（95 分），≤ 5% 良好（90），≤ 10% 合格（82），≤ 15% 待提高（74）， ≤ 25% 偏低（65），其余 55 分；阈值取自技术方案
 * §6.4「CER ≤ 3% 为优秀」并向下补齐档位。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AsrEvaluator implements Evaluator {

    /** 教学表达维度内普通话分所占的贡献权重（其余 60 由 RuleEvaluator 的文本分承担） */
    private static final int EXPRESSION_WEIGHT = 40;

    /** 超过该字错率时给出「普通话字音偏差」问题项 */
    private static final double ISSUE_CER_THRESHOLD = 0.10;

    /** 试讲稿归一化后短于该字数时认为参考不足，不产出普通话分（避免分母过小导致 CER 剧烈波动） */
    private static final int MIN_REFERENCE_LENGTH = 20;

    private final AsrClient asrClient;

    private final StorageService storageService;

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
            return skipped("试讲稿有效字数不足 " + MIN_REFERENCE_LENGTH + " 字，本次未做语音识别");
        }
        byte[] audio;
        try {
            audio = storageService.read(ctx.getAudioPath());
        } catch (BizException e) {
            log.warn(
                    "读取试讲音频失败，跳过普通话评测：audioPath={}, reason={}", ctx.getAudioPath(), e.getMessage());
            return skipped("读取试讲音频失败，本次未做语音识别");
        }
        if (!isWave(audio)) {
            log.warn("试讲音频不是 WAV，跳过普通话评测：taskId={}", ctx.getTaskId());
            return skipped("音频格式不是 WAV，本次未做语音识别（仅支持 16kHz/16bit/单声道 WAV）");
        }
        AsrTranscriptVO transcript;
        try {
            transcript = asrClient.transcribe(audio, asrProperties.getLanguage());
        } catch (Exception e) {
            // sidecar 未启动 / 超时 / 5xx：降级为不产出，评测继续
            log.warn("语音识别不可用，普通话维度本次不参与评测：taskId={}, reason={}", ctx.getTaskId(), e.getMessage());
            return skipped("语音识别服务不可用，本次未做语音识别");
        }
        String recognized = transcript == null ? null : transcript.text();
        if (!StringUtils.hasText(recognized)) {
            log.warn("语音识别结果为空，跳过普通话评测：taskId={}", ctx.getTaskId());
            return skipped("未识别到有效语音，本次未做语音识别");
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
                transcript.audioSeconds(),
                transcript.inferenceSeconds());

        return EvaluationResult.builder()
                .dimensions(dimensions)
                .issues(issues)
                .evaluators(List.of(code()))
                .mediaAnalysis(
                        Map.of(
                                "asrText",
                                recognized,
                                "cer",
                                Math.round(cer * 10000) / 10000.0,
                                "audioSeconds",
                                transcript.audioSeconds(),
                                "inferenceSeconds",
                                transcript.inferenceSeconds(),
                                "language",
                                transcript.language() == null
                                        ? asrProperties.getLanguage()
                                        : transcript.language(),
                                // 逐句建议（技术方案 §2.5 5.5）：讲稿分句 + 与转写顺序对齐
                                "sentenceFeedback",
                                SentenceFeedbackAnalyzer.analyze(ctx.getScriptText(), recognized)))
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

    /** 与 AsrController 相同的 WAV 魔数校验（RIFF....WAVE） */
    private static boolean isWave(byte[] bytes) {
        return bytes != null
                && bytes.length >= 12
                && bytes[0] == 'R'
                && bytes[1] == 'I'
                && bytes[2] == 'F'
                && bytes[3] == 'F'
                && bytes[8] == 'W'
                && bytes[9] == 'A'
                && bytes[10] == 'V'
                && bytes[11] == 'E';
    }
}
