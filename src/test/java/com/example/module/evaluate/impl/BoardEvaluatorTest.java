package com.example.module.evaluate.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.module.evaluate.Dimension;
import com.example.module.evaluate.DimensionScore;
import com.example.module.evaluate.EvaluationResult;
import com.example.module.evaluate.TrialContext;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 板书整洁度评测器单元测试 */
class BoardEvaluatorTest {

    private final BoardEvaluator evaluator = new BoardEvaluator();

    @Test
    @DisplayName("有板书指标：产出板书维度并附带原始指标")
    void producesBoardDimensionWithMetrics() {
        TrialContext context =
                TrialContext.builder()
                        .boardMetrics(
                                Map.of(
                                        "score", 86.0,
                                        "inkRatio", 0.12,
                                        "sharpScore", 90.0,
                                        "alignScore", 88.0))
                        .build();

        EvaluationResult result = evaluator.evaluate(context);

        assertTrue(result.evaluated());
        DimensionScore board = result.getDimensions().get(0);
        assertEquals(Dimension.BOARD.getKey(), board.getKey());
        assertEquals(86.0, board.getScore(), 0.001);
        assertTrue(result.getMediaAnalysis().containsKey("board"));
        assertTrue(result.getIssues().isEmpty());
    }

    @Test
    @DisplayName("无板书指标：返回空结果，引擎按剩余权重归一化到规则分")
    void returnsEmptyWithoutMetrics() {
        assertFalse(evaluator.evaluate(TrialContext.builder().build()).evaluated());
        assertFalse(
                evaluator
                        .evaluate(
                                TrialContext.builder()
                                        .boardMetrics(
                                                Map.of(
                                                        "sharpness", 100.0,
                                                        "inkRatio", 0.1))
                                        .build())
                        .evaluated());
    }

    @Test
    @DisplayName("低分与模糊：生成可解释问题")
    void generatesIssuesForLowScoreAndBlur() {
        TrialContext context =
                TrialContext.builder()
                        .boardMetrics(
                                Map.of(
                                        "score", 52.0,
                                        "inkRatio", 0.01,
                                        "sharpScore", 45.0,
                                        "alignScore", 50.0))
                        .build();

        EvaluationResult result = evaluator.evaluate(context);

        assertTrue(result.getIssues().stream().anyMatch(issue -> issue.getTitle().contains("整洁度")));
        assertTrue(result.getIssues().stream().anyMatch(issue -> issue.getTitle().contains("模糊")));
    }

    @Test
    @DisplayName("贡献权重：板书维度 40，与规则分 60 合成")
    void declaresBoardWeight() {
        assertEquals(40, evaluator.contributions().get(Dimension.BOARD).intValue());
        assertEquals(1, evaluator.contributions().size());
    }
}
