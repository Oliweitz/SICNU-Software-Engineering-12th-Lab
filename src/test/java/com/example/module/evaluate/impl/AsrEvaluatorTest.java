package com.example.module.evaluate.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.module.evaluate.DimensionScore;
import com.example.module.evaluate.EvaluationResult;
import com.example.module.evaluate.TrialContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 语音评测器单元测试：CER 计算、归一化与「无转写即不参与评测」约定 */
class AsrEvaluatorTest {

    private final AsrEvaluator evaluator = new AsrEvaluator();

    @Test
    @DisplayName("未提供转写文本：返回空结果，由引擎按剩余权重归一化")
    void noTranscriptProducesEmptyResult() {
        EvaluationResult result =
                evaluator.evaluate(TrialContext.builder().scriptText("同学们好，今天我们学习分数").build());

        assertFalse(result.evaluated());
        assertTrue(result.getDimensions().isEmpty());
    }

    @Test
    @DisplayName("转写与试讲稿一致：字错率为 0，教学表达得满分")
    void identicalTranscriptScoresFull() {
        EvaluationResult result =
                evaluator.evaluate(
                        TrialContext.builder()
                                .scriptText("同学们好今天我们学习分数")
                                .asrTranscript("同学们好，今天我们学习分数。")
                                .build());

        assertTrue(result.evaluated());
        DimensionScore dimension = result.getDimensions().get(0);
        assertEquals("expression", dimension.getKey());
        assertEquals(100.0, dimension.getScore());
        assertTrue(result.getIssues().isEmpty());
    }

    @Test
    @DisplayName("识别文本差异较大：得分下降并生成问题建议")
    void divergentTranscriptLowersScoreAndAddsIssue() {
        EvaluationResult result =
                evaluator.evaluate(
                        TrialContext.builder()
                                .scriptText("同学们今天我们来学习分数的初步认识")
                                .asrTranscript("今天天气很好")
                                .build());

        assertTrue(result.evaluated());
        assertEquals(50.0, result.getDimensions().get(0).getScore());
        assertFalse(result.getIssues().isEmpty());
    }

    @Test
    @DisplayName("CER = 编辑距离 ÷ 试讲稿长度")
    void characterErrorRate() {
        assertEquals(0.0, AsrEvaluator.characterErrorRate("abcd", "abcd"), 1e-9);
        assertEquals(0.25, AsrEvaluator.characterErrorRate("abcd", "abxd"), 1e-9);
        assertEquals(1.0, AsrEvaluator.characterErrorRate("abcd", ""), 1e-9);
    }

    @Test
    @DisplayName("归一化去除环节标记、标点与空白")
    void normalizeRemovesMarkersAndPunctuation() {
        assertEquals("导入同学们好", AsrEvaluator.normalize("[导入] 同学们好！"));
        assertEquals("", AsrEvaluator.normalize(null));
    }

    @Test
    @DisplayName("CER 分段映射到普通话分")
    void scoreMapping() {
        assertEquals(100.0, AsrEvaluator.scoreOfCer(0.1));
        assertEquals(90.0, AsrEvaluator.scoreOfCer(0.25));
        assertEquals(80.0, AsrEvaluator.scoreOfCer(0.4));
        assertEquals(70.0, AsrEvaluator.scoreOfCer(0.55));
        assertEquals(60.0, AsrEvaluator.scoreOfCer(0.7));
        assertEquals(50.0, AsrEvaluator.scoreOfCer(0.9));
    }
}
