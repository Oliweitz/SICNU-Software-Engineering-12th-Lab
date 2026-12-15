package com.example.module.evaluate.support;

import com.example.module.evaluate.SentenceFeedback;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 逐句建议分析（技术方案 §2.5 5.5）
 *
 * <p>把试讲稿按句切分，逐句检查三类可解释问题：
 *
 * <ul>
 *   <li><b>口头禅</b>：句中出现「嗯 / 啊 / 那个 / 就是 / 然后」等填充词；
 *   <li><b>句子过长</b>：单句超过 55 字，学生听感容易跟不上；
 *   <li><b>转写偏差</b>：已做语音识别时，原句与识别文本的字符二元组重合度过低，提示放慢语速、吐字清晰。
 * </ul>
 *
 * <p>每句都给出 {@code demoText} 示范话术，前端用浏览器语音合成朗读，落到需求 5.4「示范片段」。 本类只做纯文本计算，便于单测与远程评测复用。
 */
public final class SentenceFeedbackAnalyzer {

    /** 单次最多返回的句子数，避免长稿把报告撑爆 */
    public static final int MAX_ITEMS = 12;

    /** 超过该字数视为长句 */
    public static final int LONG_SENTENCE_CHARS = 55;

    private static final Pattern SENTENCE_PATTERN = Pattern.compile("[^。！？!?；;\\n]+[。！？!?；;]?");

    private static final Pattern MARKER_PATTERN = Pattern.compile("\\[([^]]+)]");

    private static final Pattern FILLER_PATTERN = Pattern.compile("嗯+|啊+|那个|这个|就是|然后|对吧");

    private SentenceFeedbackAnalyzer() {}

    /**
     * 分析试讲稿
     *
     * @param script 试讲稿（含 [环节] 标记）
     * @param asrTranscript 语音识别文本，可为空
     * @return 逐句建议（按原文顺序，最多 {@link #MAX_ITEMS} 条）
     */
    public static List<SentenceFeedback> analyze(String script, String asrTranscript) {
        if (script == null || script.isBlank()) {
            return List.of();
        }
        String transcript = normalize(asrTranscript);
        List<SentenceFeedback> feedbacks = new ArrayList<>();
        Matcher sentenceMatcher = SENTENCE_PATTERN.matcher(script);
        String stage = "全文";
        int index = 0;
        while (sentenceMatcher.find() && feedbacks.size() < MAX_ITEMS) {
            String raw = sentenceMatcher.group().trim();
            if (raw.isEmpty()) {
                continue;
            }
            Matcher markerMatcher = MARKER_PATTERN.matcher(raw);
            while (markerMatcher.find()) {
                stage = markerMatcher.group(1);
            }
            String text = MARKER_PATTERN.matcher(raw).replaceAll("").trim();
            if (text.length() < 4) {
                continue;
            }
            index++;
            feedbacks.add(build(index, stage, text, transcript));
        }
        return feedbacks;
    }

    private static SentenceFeedback build(int index, String stage, String text, String transcript) {
        String plain = text.replaceAll("\\s", "");
        Matcher fillerMatcher = FILLER_PATTERN.matcher(plain);
        if (fillerMatcher.find()) {
            String demo = FILLER_PATTERN.matcher(plain).replaceAll("").replaceAll("^[，,、]+", "");
            return new SentenceFeedback(
                    index,
                    stage,
                    text,
                    "WARN",
                    "句子含口头禅「" + fillerMatcher.group() + "」",
                    "删除填充词，用短暂停顿替代，让表达更干净利落。",
                    demo.isBlank() ? plain : demo);
        }
        if (plain.length() > LONG_SENTENCE_CHARS) {
            return new SentenceFeedback(
                    index,
                    stage,
                    text,
                    "INFO",
                    "句子偏长（" + plain.length() + " 字）",
                    "建议在语义停顿处拆成 2~3 个短句，便于学生跟随。",
                    splitLongSentence(plain));
        }
        if (transcript.length() > 0 && plain.length() >= 8) {
            double overlap = bigramOverlap(plain, transcript);
            if (overlap < 0.35) {
                return new SentenceFeedback(
                        index,
                        stage,
                        text,
                        "WARN",
                        "该句语音转写偏差较大",
                        "可能是语速过快或吐字不清，建议放慢语速、逐字咬准，再对照识别文本复盘。",
                        plain);
            }
        }
        return new SentenceFeedback(index, stage, text, "INFO", "", "表达完整，可作为示范朗读。", plain);
    }

    /** 长句拆分：在中间位置前最近的逗号处断句，找不到时按中间硬拆 */
    private static String splitLongSentence(String plain) {
        int middle = plain.length() / 2;
        int split = -1;
        for (int i = Math.min(middle + 8, plain.length() - 1); i >= Math.max(0, middle - 8); i--) {
            char ch = plain.charAt(i);
            if (ch == '，' || ch == ',' || ch == '、') {
                split = i;
                break;
            }
        }
        if (split < 0) {
            // 没有可断句的逗号：按中间硬拆，保留全部字符
            return plain.substring(0, middle) + "。" + plain.substring(middle);
        }
        String first = plain.substring(0, split).replaceAll("[，,、]+$", "");
        String second = plain.substring(split + 1).replaceAll("^[，,、]+", "");
        if (second.isBlank()) {
            return plain;
        }
        return first + "。" + second;
    }

    /** 字符二元组重合度：衡量原句在识别文本中的命中比例（0~1） */
    private static double bigramOverlap(String sentence, String transcript) {
        Set<String> sentenceBigrams = bigrams(sentence);
        if (sentenceBigrams.isEmpty()) {
            return 1;
        }
        Set<String> transcriptBigrams = bigrams(transcript);
        long hit = sentenceBigrams.stream().filter(transcriptBigrams::contains).count();
        return hit * 1.0 / sentenceBigrams.size();
    }

    private static Set<String> bigrams(String text) {
        Set<String> grams = new HashSet<>();
        for (int i = 0; i + 1 < text.length(); i++) {
            grams.add(text.substring(i, i + 2));
        }
        return grams;
    }

    private static String normalize(String text) {
        if (text == null) {
            return "";
        }
        return text.replaceAll("[\\s。！？!?；;，,、：:]", "");
    }
}
