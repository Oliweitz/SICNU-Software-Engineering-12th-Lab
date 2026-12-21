package com.example.module.shadowing.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.common.BizException;
import com.example.common.PageResult;
import com.example.common.ResultCode;
import com.example.module.asr.client.AsrClient;
import com.example.module.asr.config.AsrProperties;
import com.example.module.asr.dto.AsrTranscriptVO;
import com.example.module.evaluate.SentenceFeedback;
import com.example.module.evaluate.impl.AsrEvaluator;
import com.example.module.evaluate.support.CerCalculator;
import com.example.module.evaluate.support.PitchMetrics;
import com.example.module.evaluate.support.SentenceFeedbackAnalyzer;
import com.example.module.evaluate.support.VolumeMetrics;
import com.example.module.shadowing.dto.ShadowingResultVO;
import com.example.module.shadowing.entity.ShadowingRecord;
import com.example.module.shadowing.mapper.ShadowingRecordMapper;
import com.example.security.LoginUser;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 跟读训练评测服务（题目需求 7.1：入门——跟读训练、语音语调纠正）
 *
 * <p>链路：WAV → 本地 SenseVoice 转写（{@link AsrClient}） → 与跟读原文计算字错率（{@link CerCalculator}）与普通话分（{@link
 * AsrEvaluator#scoreOfCer}） → 音量指标（{@link VolumeMetrics}） → 语调 / 音高指标（{@link PitchMetrics}） → 语速分 →
 * 逐句对比（{@link SentenceFeedbackAnalyzer}）→ 落库 {@code shadowing_record}。
 *
 * <p>综合得分按有效项权重归一化：普通话 50 + 语调 20 + 音量 15 + 语速 15；音量 / 语调无有效人声时该项不参与加权。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ShadowingService {

    private static final int MAX_REFERENCE_LENGTH = 500;

    private static final int MAX_TRANSCRIPT_LENGTH = 2000;

    private static final DateTimeFormatter DATE_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final int WEIGHT_PRONUNCIATION = 50;

    private static final int WEIGHT_INTONATION = 20;

    private static final int WEIGHT_VOLUME = 15;

    private static final int WEIGHT_FLUENCY = 15;

    /** 理想语速区间（字/分钟） */
    private static final double IDEAL_MIN_CPM = 120.0;

    private static final double IDEAL_MAX_CPM = 280.0;

    private final AsrClient asrClient;

    private final AsrProperties asrProperties;

    private final ShadowingRecordMapper recordMapper;

    private final ObjectMapper objectMapper;

    /**
     * 评测一次跟读并落库
     *
     * @param current 当前学生
     * @param referenceText 跟读原文
     * @param wav 16bit PCM WAV 字节
     * @return 评测结果（含记录 id）
     */
    public ShadowingResultVO evaluate(LoginUser current, String referenceText, byte[] wav) {
        String reference = normalizeReference(referenceText);
        ensureAsrReady();
        AsrTranscriptVO transcript = asrClient.transcribe(wav, "zh");
        String text =
                transcript == null || transcript.text() == null ? "" : transcript.text().trim();
        if (text.length() > MAX_TRANSCRIPT_LENGTH) {
            text = text.substring(0, MAX_TRANSCRIPT_LENGTH);
        }
        double cer = CerCalculator.cer(reference, text);
        int charCount = countChars(text);
        double audioSeconds = transcript == null ? 0 : Math.max(0, transcript.audioSeconds());
        double charsPerMinute = audioSeconds > 0 ? charCount * 60.0 / audioSeconds : 0;
        double pronunciationScore = AsrEvaluator.scoreOfCer(cer);

        Optional<VolumeMetrics.Result> volume = VolumeMetrics.evaluate(wav);
        Optional<PitchMetrics.Result> pitch = PitchMetrics.evaluate(wav);
        Double volumeScore = volume.map(volumeResult -> (double) volumeResult.score()).orElse(null);
        Double intonationScore =
                pitch.map(pitchResult -> (double) pitchResult.score()).orElse(null);
        Double fluencyScore = fluencyScore(charsPerMinute, audioSeconds);
        double totalScore =
                weightedTotal(pronunciationScore, volumeScore, intonationScore, fluencyScore);

        List<SentenceFeedback> sentenceFeedbacks =
                SentenceFeedbackAnalyzer.analyze(reference, text);
        List<String> issues = new ArrayList<>();
        List<String> suggestions = new ArrayList<>();
        collectIssueAdvice(
                cer,
                sentenceFeedbacks,
                volume,
                pitch,
                fluencyScore,
                charsPerMinute,
                issues,
                suggestions);
        if (suggestions.isEmpty()) {
            suggestions.add("表现不错：可保持当前语速与语调，尝试更长的段落或更快的语速。");
        }

        Map<String, Object> volumeMap = volume.map(ShadowingService::volumeMap).orElse(null);
        Map<String, Object> intonationMap = pitch.map(ShadowingService::intonationMap).orElse(null);
        LocalDateTime now = LocalDateTime.now();

        ShadowingRecord record = new ShadowingRecord();
        record.setUserId(current.getId());
        record.setReferenceText(reference);
        record.setTranscript(text);
        record.setCer(toDecimal(cer, 4));
        record.setPronunciationScore(toDecimal(pronunciationScore, 1));
        record.setVolumeScore(toDecimalOrNull(volumeScore));
        record.setIntonationScore(toDecimalOrNull(intonationScore));
        record.setFluencyScore(toDecimalOrNull(fluencyScore));
        record.setTotalScore(toDecimal(totalScore, 1));
        record.setCharCount(charCount);
        record.setCharsPerMinute(toDecimal(charsPerMinute, 1));
        record.setAudioSeconds(toDecimal(audioSeconds, 2));
        record.setFeedbackJson(
                toJson(
                        new FeedbackPayload(
                                sentenceFeedbacks, volumeMap, intonationMap, issues, suggestions)));
        record.setCreatedAt(now);
        record.setUpdatedAt(now);
        recordMapper.insert(record);
        log.info(
                "跟读训练评测完成：userId={}, recordId={}, cer={}, totalScore={}",
                current.getId(),
                record.getId(),
                String.format("%.4f", cer),
                totalScore);

        return toVo(record, sentenceFeedbacks, volumeMap, intonationMap, issues, suggestions);
    }

    /** 当前用户的跟读训练历史（分页，按时间倒序） */
    public PageResult<ShadowingResultVO> records(LoginUser current, long pageNum, long pageSize) {
        Page<ShadowingRecord> page =
                recordMapper.selectPage(
                        new Page<>(pageNum, pageSize),
                        Wrappers.<ShadowingRecord>lambdaQuery()
                                .eq(ShadowingRecord::getUserId, current.getId())
                                .orderByDesc(ShadowingRecord::getId));
        List<ShadowingResultVO> records = page.getRecords().stream().map(this::toVo).toList();
        return new PageResult<>(page.getTotal(), records);
    }

    private String normalizeReference(String referenceText) {
        if (!StringUtils.hasText(referenceText)) {
            throw new BizException(ResultCode.BAD_REQUEST, "请填写跟读原文");
        }
        String reference = referenceText.trim().replaceAll("\\s+", " ");
        if (reference.length() < 2) {
            throw new BizException(ResultCode.BAD_REQUEST, "跟读原文过短，至少 2 个字");
        }
        if (reference.length() > MAX_REFERENCE_LENGTH) {
            throw new BizException(
                    ResultCode.BAD_REQUEST, "跟读原文不超过 " + MAX_REFERENCE_LENGTH + " 字");
        }
        return reference;
    }

    private void ensureAsrReady() {
        if (!asrProperties.isEnabled()) {
            throw new BizException(ResultCode.NOT_FOUND, "语音识别未启用");
        }
        if (!StringUtils.hasText(asrProperties.getToken())) {
            throw new BizException(ResultCode.NOT_FOUND, "语音识别未配置 ASR_TOKEN");
        }
    }

    /** 语速分：120~280 字/分钟满分；偏慢 / 偏快按差值线性扣分（下限 50 / 55） */
    static Double fluencyScore(double charsPerMinute, double audioSeconds) {
        if (audioSeconds <= 0 || charsPerMinute <= 0) {
            return null;
        }
        if (charsPerMinute >= IDEAL_MIN_CPM && charsPerMinute <= IDEAL_MAX_CPM) {
            return 100.0;
        }
        if (charsPerMinute < IDEAL_MIN_CPM) {
            return round1(Math.max(50, 100 - (IDEAL_MIN_CPM - charsPerMinute) * 0.25));
        }
        return round1(Math.max(55, 100 - (charsPerMinute - IDEAL_MAX_CPM) * 0.25));
    }

    /** 综合得分：按有效项权重归一化（普通话必然有效） */
    static double weightedTotal(
            double pronunciationScore,
            Double volumeScore,
            Double intonationScore,
            Double fluencyScore) {
        double weighted = pronunciationScore * WEIGHT_PRONUNCIATION;
        double weights = WEIGHT_PRONUNCIATION;
        if (volumeScore != null) {
            weighted += volumeScore * WEIGHT_VOLUME;
            weights += WEIGHT_VOLUME;
        }
        if (intonationScore != null) {
            weighted += intonationScore * WEIGHT_INTONATION;
            weights += WEIGHT_INTONATION;
        }
        if (fluencyScore != null) {
            weighted += fluencyScore * WEIGHT_FLUENCY;
            weights += WEIGHT_FLUENCY;
        }
        return round1(weighted / weights);
    }

    private void collectIssueAdvice(
            double cer,
            List<SentenceFeedback> sentenceFeedbacks,
            Optional<VolumeMetrics.Result> volume,
            Optional<PitchMetrics.Result> pitch,
            Double fluencyScore,
            double charsPerMinute,
            List<String> issues,
            List<String> suggestions) {
        for (SentenceFeedback feedback : sentenceFeedbacks) {
            if (!"INFO".equals(feedback.level())) {
                issues.add("第 " + feedback.index() + " 句：" + feedback.issue());
                addDistinct(suggestions, feedback.suggestion());
            }
        }
        if (cer > 0.10) {
            issues.add(String.format("字错率偏高（%.1f%%）：识别文本与跟读原文偏差较大", cer * 100));
            addDistinct(suggestions, "对照原文逐句慢读，重点纠正平翘舌、前后鼻音与多音字，读准后再逐步提速。");
        }
        if (volume.isPresent()) {
            for (String finding : volume.get().findings()) {
                issues.add(finding);
                addDistinct(suggestions, finding);
            }
        }
        if (pitch.isPresent()) {
            for (String finding : pitch.get().findings()) {
                issues.add(finding);
                addDistinct(suggestions, finding);
            }
        }
        if (fluencyScore != null && fluencyScore < 100) {
            if (charsPerMinute < IDEAL_MIN_CPM) {
                issues.add(String.format("语速偏慢（%.0f 字/分钟，理想 120~280）", charsPerMinute));
                addDistinct(suggestions, "适当加快语速，按意群连读，减少不必要的停顿，目标 120~280 字/分钟。");
            } else {
                issues.add(String.format("语速偏快（%.0f 字/分钟，理想 120~280）", charsPerMinute));
                addDistinct(suggestions, "放慢语速，给重点内容留出停顿，目标 120~280 字/分钟。");
            }
        }
    }

    private static void addDistinct(List<String> target, String value) {
        if (StringUtils.hasText(value) && !target.contains(value)) {
            target.add(value);
        }
    }

    /** 有效字数：仅统计汉字、字母与数字（去掉标点与空白） */
    static int countChars(String text) {
        if (!StringUtils.hasText(text)) {
            return 0;
        }
        return text.replaceAll("[^\\u4e00-\\u9fffA-Za-z0-9]", "").length();
    }

    private static Map<String, Object> volumeMap(VolumeMetrics.Result result) {
        Map<String, Object> features = new LinkedHashMap<>();
        features.put("averageDb", round1(result.averageDb()));
        features.put("stabilityDb", round1(result.stabilityDb()));
        features.put("silenceRatio", round3(result.silenceRatio()));
        features.put("clippingRatio", round3(result.clippingRatio()));
        features.put("score", result.score());
        return features;
    }

    private static Map<String, Object> intonationMap(PitchMetrics.Result result) {
        Map<String, Object> features = new LinkedHashMap<>();
        features.put("meanHz", result.meanHz());
        features.put("pitchRangeSemitones", result.pitchRangeSemitones());
        features.put("pitchStdSemitones", result.pitchStdSemitones());
        features.put("voicedRatio", result.voicedRatio());
        features.put("score", result.score());
        return features;
    }

    private ShadowingResultVO toVo(
            ShadowingRecord record,
            List<SentenceFeedback> feedbacks,
            Map<String, Object> volume,
            Map<String, Object> intonation,
            List<String> issues,
            List<String> suggestions) {
        return ShadowingResultVO.builder()
                .id(record.getId())
                .referenceText(record.getReferenceText())
                .transcript(record.getTranscript())
                .cer(toDouble(record.getCer()))
                .pronunciationScore(toDouble(record.getPronunciationScore()))
                .volumeScore(toDouble(record.getVolumeScore()))
                .intonationScore(toDouble(record.getIntonationScore()))
                .fluencyScore(toDouble(record.getFluencyScore()))
                .totalScore(toDouble(record.getTotalScore()))
                .charCount(record.getCharCount())
                .charsPerMinute(toDouble(record.getCharsPerMinute()))
                .audioSeconds(toDouble(record.getAudioSeconds()))
                .sentenceFeedbacks(feedbacks)
                .volume(volume)
                .intonation(intonation)
                .issues(issues)
                .suggestions(suggestions)
                .createdAt(
                        record.getCreatedAt() == null
                                ? null
                                : record.getCreatedAt().format(DATE_TIME))
                .build();
    }

    /** 历史记录 → VO：从 feedback_json 还原逐句反馈 / 指标 / 建议 */
    private ShadowingResultVO toVo(ShadowingRecord record) {
        List<SentenceFeedback> feedbacks = List.of();
        Map<String, Object> volume = null;
        Map<String, Object> intonation = null;
        List<String> issues = List.of();
        List<String> suggestions = List.of();
        if (StringUtils.hasText(record.getFeedbackJson())) {
            try {
                JsonNode root = objectMapper.readTree(record.getFeedbackJson());
                if (root.path("sentenceFeedbacks").isArray()) {
                    feedbacks =
                            objectMapper.convertValue(
                                    root.path("sentenceFeedbacks"),
                                    new TypeReference<List<SentenceFeedback>>() {});
                }
                if (root.path("volume").isObject()) {
                    volume =
                            objectMapper.convertValue(
                                    root.path("volume"),
                                    new TypeReference<Map<String, Object>>() {});
                }
                if (root.path("intonation").isObject()) {
                    intonation =
                            objectMapper.convertValue(
                                    root.path("intonation"),
                                    new TypeReference<Map<String, Object>>() {});
                }
                if (root.path("issues").isArray()) {
                    issues =
                            objectMapper.convertValue(
                                    root.path("issues"), new TypeReference<List<String>>() {});
                }
                if (root.path("suggestions").isArray()) {
                    suggestions =
                            objectMapper.convertValue(
                                    root.path("suggestions"), new TypeReference<List<String>>() {});
                }
            } catch (Exception e) {
                log.warn("解析跟读反馈 JSON 失败：recordId={}, reason={}", record.getId(), e.getMessage());
            }
        }
        return toVo(record, feedbacks, volume, intonation, issues, suggestions);
    }

    private String toJson(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            log.warn("序列化跟读反馈失败：{}", e.getMessage());
            return null;
        }
    }

    private static BigDecimal toDecimal(double value, int scale) {
        return BigDecimal.valueOf(value).setScale(scale, RoundingMode.HALF_UP);
    }

    private static BigDecimal toDecimalOrNull(Double value) {
        return value == null ? null : toDecimal(value, 1);
    }

    private static Double toDouble(BigDecimal value) {
        return value == null ? null : value.doubleValue();
    }

    private static double round1(double value) {
        return Math.round(value * 10) / 10.0;
    }

    private static double round3(double value) {
        return Math.round(value * 1000) / 1000.0;
    }

    /** 落库 feedback_json 的结构 */
    private record FeedbackPayload(
            List<SentenceFeedback> sentenceFeedbacks,
            Map<String, Object> volume,
            Map<String, Object> intonation,
            List<String> issues,
            List<String> suggestions) {}
}
