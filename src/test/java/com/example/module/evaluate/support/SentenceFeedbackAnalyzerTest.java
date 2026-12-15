package com.example.module.evaluate.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.module.evaluate.SentenceFeedback;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 逐句建议单元测试 */
class SentenceFeedbackAnalyzerTest {

    @Test
    @DisplayName("口头禅：标记 WARN 且示范话术已删除填充词")
    void flagsFillerWords() {
        List<SentenceFeedback> feedbacks =
                SentenceFeedbackAnalyzer.analyze("[导入] 嗯，同学们今天我们来学习分数。", null);

        assertEquals(1, feedbacks.size());
        SentenceFeedback feedback = feedbacks.get(0);
        assertEquals("导入", feedback.stage());
        assertEquals("WARN", feedback.level());
        assertTrue(feedback.issue().contains("口头禅"));
        assertFalse(feedback.demoText().startsWith("嗯"));
    }

    @Test
    @DisplayName("长句：提示拆分并给出断句后的示范话术")
    void splitsLongSentence() {
        String longSentence = "请同学们观察老师手中的月饼并把一个月饼平均分成两份同时思考每一份表示的分数单位是什么以及它和整块月饼之间的关系是什么。";

        List<SentenceFeedback> feedbacks = SentenceFeedbackAnalyzer.analyze(longSentence, null);

        assertEquals(1, feedbacks.size());
        assertTrue(feedbacks.get(0).issue().contains("偏长"));
        assertTrue(feedbacks.get(0).demoText().contains("。"));
        assertFalse(feedbacks.get(0).demoText().equals(longSentence));
    }

    @Test
    @DisplayName("正常句：无问题，示范话术即原句")
    void keepsNormalSentenceAsDemo() {
        List<SentenceFeedback> feedbacks =
                SentenceFeedbackAnalyzer.analyze("今天我们一起学习分数的初步认识。", null);

        assertEquals(1, feedbacks.size());
        assertEquals("", feedbacks.get(0).issue());
        assertTrue(feedbacks.get(0).demoText().contains("分数"));
    }

    @Test
    @DisplayName("转写偏差：识别文本与原句几乎不重合时提示放慢语速")
    void flagsTranscriptMismatch() {
        List<SentenceFeedback> feedbacks =
                SentenceFeedbackAnalyzer.analyze("今天我们来学习分数的初步认识。", "完全无关的识别文本内容");

        assertEquals(1, feedbacks.size());
        assertEquals("WARN", feedbacks.get(0).level());
        assertTrue(feedbacks.get(0).issue().contains("转写偏差"));
    }

    @Test
    @DisplayName("空稿：返回空列表而不是异常")
    void handlesEmptyScript() {
        assertTrue(SentenceFeedbackAnalyzer.analyze(null, null).isEmpty());
        assertTrue(SentenceFeedbackAnalyzer.analyze("   ", null).isEmpty());
    }
}
