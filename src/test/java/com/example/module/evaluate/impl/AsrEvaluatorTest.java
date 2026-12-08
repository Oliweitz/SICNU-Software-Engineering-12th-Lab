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
    @DisplayName("归一化去除环节标记、板书行、标点与空白")
    void normalizeRemovesMarkersAndPunctuation() {
        assertEquals("同学们好", AsrEvaluator.normalize("[导入] 同学们好！"));
        assertEquals("", AsrEvaluator.normalize(null));
        assertEquals(
                "同学们好",
                AsrEvaluator.normalize("[导入] 同学们好！\n[板书] 分数 1/2 平均分"));
    }

    @Test
    @DisplayName("环节标记与板书内容不参与比对，不会抬高字错率")
    void markersAndBoardDoNotInflateCer() {
        EvaluationResult result =
                evaluator.evaluate(
                        TrialContext.builder()
                                .scriptText("[导入] 同学们好，今天我们学习分数。\n[板书] 1/2 平均分")
                                .asrTranscript("同学们好今天我们学习分数")
                                .build());

        assertEquals(100.0, result.getDimensions().get(0).getScore());
    }

    @Test
    @DisplayName("超长文本：跳过 ASR 评测，避免编辑距离拖慢提交接口")
    void overlongInputIsSkipped() {
        String overlong = "好".repeat(5001);
        TrialContext context =
                TrialContext.builder().scriptText(overlong).asrTranscript(overlong).build();

        assertFalse(AsrEvaluator.isApplicable(overlong, overlong));
        assertFalse(evaluator.evaluate(context).evaluated());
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
