package com.example.module.evaluate.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.module.evaluate.support.SentenceFeedbackAnalyzer.Level;
import com.example.module.evaluate.support.SentenceFeedbackAnalyzer.SentenceFeedback;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 逐句建议：分句、顺序对齐与档位判定（纯计算，不触网、不依赖 Spring） */
class SentenceFeedbackAnalyzerTest {

    @Test
    @DisplayName("转写与讲稿一致：逐句 0 偏差，全部判为清晰且不给建议")
    void allSentencesGood() {
        String script = "同学们好，今天我们来学习分数的初步认识。请大家拿出练习本。";
        String transcript = "同学们好今天我们来学习分数的初步认识请大家拿出练习本";

        List<SentenceFeedback> feedbacks = SentenceFeedbackAnalyzer.analyze(script, transcript);

        assertEquals(2, feedbacks.size());
        assertEquals(1, feedbacks.get(0).index());
        assertEquals(0.0, feedbacks.get(0).cer(), 0.0001);
        assertEquals(Level.GOOD, feedbacks.get(0).level());
        assertNull(feedbacks.get(0).suggestion());
        assertEquals(Level.GOOD, feedbacks.get(1).level());
    }

    @Test
    @DisplayName("少量字音偏差：判为 WARN 并给出放慢语速的建议")
    void partialMissBecomesWarn() {
        String script = "今天我们学习分数的初步认识。";
        String transcript = "今天我们学习分数的出步认实";

        List<SentenceFeedback> feedbacks = SentenceFeedbackAnalyzer.analyze(script, transcript);

        assertEquals(1, feedbacks.size());
        SentenceFeedback feedback = feedbacks.get(0);
        assertEquals(Level.WARN, feedback.level());
        assertTrue(feedback.cer() > 0.10 && feedback.cer() <= 0.30, "cer=" + feedback.cer());
        assertNotNull(feedback.suggestion());
        assertTrue(feedback.suggestion().contains("放慢语速"), feedback.suggestion());
    }

    @Test
    @DisplayName("整句没被识别：判为 BAD，提示漏讲或吞字")
    void missingSentenceMarkedBad() {
        String script = "今天我们学习分数的初步认识。请大家观察大屏幕上的图形。课后请完成练习册第一页。";
        String transcript = "今天我们学习分数的初步认识课后请完成练习册第一页";

        List<SentenceFeedback> feedbacks = SentenceFeedbackAnalyzer.analyze(script, transcript);

        assertEquals(3, feedbacks.size());
        assertEquals(Level.GOOD, feedbacks.get(0).level());
        SentenceFeedback missing = feedbacks.get(1);
        assertEquals(Level.BAD, missing.level());
        assertEquals(1.0, missing.cer(), 0.0001);
        assertTrue(missing.suggestion().contains("未检测到该句"), missing.suggestion());
        assertEquals(Level.GOOD, feedbacks.get(2).level());
    }

    @Test
    @DisplayName("对齐后差异过大：判为 BAD 并提示逐句跟读")
    void largeDeviationBecomesBad() {
        String script = "请同学们认真观察黑板上的图形并说出你的发现。";
        String transcript = "请同学们看黑板说发现";

        List<SentenceFeedback> feedbacks = SentenceFeedbackAnalyzer.analyze(script, transcript);

        assertEquals(1, feedbacks.size());
        assertEquals(Level.BAD, feedbacks.get(0).level());
        assertTrue(feedbacks.get(0).cer() > 0.30, "cer=" + feedbacks.get(0).cer());
        assertTrue(feedbacks.get(0).suggestion().contains("逐句跟读"), feedbacks.get(0).suggestion());
    }

    @Test
    @DisplayName("[板书] 等标记与标点不参与比对，也不单独成句")
    void markersAndPunctuationIgnored() {
        String script = "[板书] 分数的分母表示平均分成几份。[板书] 好的。";
        String transcript = "分数的分母表示平均分成几份";

        List<SentenceFeedback> feedbacks = SentenceFeedbackAnalyzer.analyze(script, transcript);

        assertEquals(1, feedbacks.size());
        assertEquals(1, feedbacks.get(0).index());
        assertEquals(Level.GOOD, feedbacks.get(0).level());
    }

    @Test
    @DisplayName("无转写或无讲稿：返回空列表（不产出逐句建议）")
    void emptyInputReturnsEmptyList() {
        assertTrue(SentenceFeedbackAnalyzer.analyze("同学们好，今天我们来学习分数的初步认识。", "").isEmpty());
        assertTrue(SentenceFeedbackAnalyzer.analyze(null, "同学们好").isEmpty());
    }

    @Test
    @DisplayName("句子过多时只保留前 40 句，避免报告页列表过长")
    void capsAtMaxSentences() {
        StringBuilder script = new StringBuilder();
        StringBuilder transcript = new StringBuilder();
        for (int i = 1; i <= 50; i++) {
            script.append("这是第").append(i).append("句完整的教学表述内容。");
            transcript.append("这是第").append(i).append("句完整的教学表述内容");
        }

        List<SentenceFeedback> feedbacks =
                SentenceFeedbackAnalyzer.analyze(script.toString(), transcript.toString());

        assertEquals(SentenceFeedbackAnalyzer.MAX_SENTENCES, feedbacks.size());
    }
}
