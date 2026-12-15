package com.example.module.evaluate.support;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 逐句建议（技术方案 §2.5 5.5）：试讲稿分句 → 与 ASR 转写按顺序对齐 → 逐句算字错率并给出建议
 *
 * <p>ASR 只返回整段文本、不带时间戳，因此这里用「顺序锚点对齐」近似逐句定位：以句首若干字作为锚点，
 * 在转写文本中从**上一句的结束位置**向后查找，命中后取等长窗口计算该句字错率；锚点找不到即视为该句 未被识别（漏讲或语速过快吞字）。这是纯计算类，不做 IO、不依赖 Spring，便于单测。
 *
 * <p>口径与 {@code CerCalculator} 保持一致：比对前先去标记（{@code [板书]}）、标点与空白， 避免这些差异被算成发音错误。
 */
public final class SentenceFeedbackAnalyzer {

    /** 单次最多分析的句子数：报告页逐句列表不宜过长，超出部分不再细化 */
    public static final int MAX_SENTENCES = 40;

    /** 归一化后短于该字数的片段不单独成句（例如只有 {@code [板书]} 的标记行） */
    public static final int MIN_SENTENCE_CHARS = 4;

    /** 「念得清楚」的字错率上限，超过即给出逐句建议 */
    private static final double GOOD_CER = 0.10;

    /** 偏差较大但仍能对齐上的字错率上限，超过即判为差异过大 */
    private static final double WARN_CER = 0.30;

    /** 句末标点（中英文）与换行作为分句边界 */
    private static final Pattern SENTENCE_END = Pattern.compile("[。！？!?；;\\n\\r]+");

    /** 锚点长度从长到短尝试：长锚点定位更准，短锚点容忍识别错误 */
    private static final int[] ANCHOR_LENGTHS = {6, 4, 3, 2};

    /** 单句展示文本的最大字数，超出截断 */
    private static final int MAX_TEXT_CHARS = 60;

    private SentenceFeedbackAnalyzer() {}

    /**
     * 生成逐句建议
     *
     * @param script 试讲稿原文（可含 {@code [环节]} / {@code [板书]} 标记与标点）
     * @param transcript ASR 识别文本（整段，无时间戳）
     * @return 按讲稿顺序排列的逐句建议；讲稿或转写为空时返回空列表
     */
    public static List<SentenceFeedback> analyze(String script, String transcript) {
        List<SentenceFeedback> feedbacks = new ArrayList<>();
        String normalizedTranscript = CerCalculator.normalize(transcript);
        if (script == null || script.isBlank() || normalizedTranscript.isEmpty()) {
            return feedbacks;
        }
        int cursor = 0;
        int index = 0;
        for (String raw : SENTENCE_END.split(script)) {
            String text = raw == null ? "" : raw.trim();
            String reference = CerCalculator.normalize(text);
            if (reference.length() < MIN_SENTENCE_CHARS) {
                continue;
            }
            if (feedbacks.size() >= MAX_SENTENCES) {
                break;
            }
            index++;
            int start = locate(normalizedTranscript, reference, cursor);
            if (start < 0) {
                // 锚点在全文中都找不到：认为该句没被识别到（漏讲 / 吞字）
                feedbacks.add(
                        new SentenceFeedback(
                                index,
                                abbreviate(text),
                                1.0,
                                Level.BAD,
                                "录音中未检测到该句，可能漏讲或语速过快导致识别失败，建议对照讲稿补讲并放慢语速。"));
                continue;
            }
            int end = Math.min(normalizedTranscript.length(), start + reference.length());
            double cer = CerCalculator.cer(reference, normalizedTranscript.substring(start, end));
            cursor = end;
            Level level = levelOf(cer);
            feedbacks.add(
                    new SentenceFeedback(
                            index, abbreviate(text), round4(cer), level, suggestionOf(level, cer)));
        }
        return feedbacks;
    }

    /**
     * 在转写文本中定位句子的起点
     *
     * @param transcript 归一化后的转写文本
     * @param sentence 归一化后的句子
     * @param from 起始搜索位置（上一句的结束位置，保证顺序不回退）
     * @return 命中位置；所有锚点长度都找不到时返回 -1
     */
    private static int locate(String transcript, String sentence, int from) {
        if (from >= transcript.length()) {
            return -1;
        }
        for (int anchorLength : ANCHOR_LENGTHS) {
            int size = Math.min(anchorLength, sentence.length());
            int position = transcript.indexOf(sentence.substring(0, size), from);
            if (position >= 0) {
                return position;
            }
        }
        return -1;
    }

    private static Level levelOf(double cer) {
        if (cer <= GOOD_CER) {
            return Level.GOOD;
        }
        return cer <= WARN_CER ? Level.WARN : Level.BAD;
    }

    private static String suggestionOf(Level level, double cer) {
        if (level == Level.GOOD) {
            return null;
        }
        if (level == Level.WARN) {
            return String.format("该句字音辨识度偏低（偏差 %.0f%%），建议放慢语速、加重关键字咬字，避免连读吞音。", cer * 100);
        }
        return String.format("该句与讲稿差异较大（偏差 %.0f%%），建议逐句跟读练习，重点纠正易错字音。", cer * 100);
    }

    private static String abbreviate(String text) {
        return text.length() <= MAX_TEXT_CHARS ? text : text.substring(0, MAX_TEXT_CHARS) + "…";
    }

    private static double round4(double value) {
        return Math.round(value * 10000) / 10000.0;
    }

    /** 逐句清晰度档位：{@code GOOD} 清晰 / {@code WARN} 有偏差 / {@code BAD} 差异过大或未识别 */
    public enum Level {
        GOOD,
        WARN,
        BAD
    }

    /**
     * 单句建议
     *
     * @param index 句子序号（从 1 开始，按讲稿顺序）
     * @param text 讲稿原句（超长截断）
     * @param cer 该句字错率（0~1，未对齐时为 1.0）
     * @param level 清晰度档位
     * @param suggestion 面向学生的建议；清晰句为 {@code null}
     */
    public record SentenceFeedback(
            int index, String text, double cer, Level level, String suggestion) {}
}
