package com.example.module.evaluate.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.module.evaluate.Dimension;
import com.example.module.evaluate.DimensionScore;
import com.example.module.evaluate.EvaluationEngine;
import com.example.module.evaluate.EvaluationResult;
import com.example.module.evaluate.IssueLevel;
import com.example.module.evaluate.TrialContext;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 教姿教态评测器单元测试：自评折算、缺失回退与引擎维度排除 */
class PostureEvaluatorTest {

    private final PostureEvaluator evaluator = new PostureEvaluator();

    private static TrialContext context(Map<String, Integer> selfAssessment) {
        return TrialContext.builder()
                .taskId(1L)
                .scriptText("[导入] 同学们好，今天学习分数的初步认识。[板书] 分数 1/2")
                .selfAssessment(selfAssessment)
                .build();
    }

    @Test
    @DisplayName("贡献契约：独占教姿教态维度，权重 100")
    void contributesPostureOnly() {
        assertEquals(Map.of(Dimension.POSTURE, 100), evaluator.contributions());
    }

    @Test
    @DisplayName("自评 5 分：折算 100 分并附带自评提示")
    void fullRatingScoresHundred() {
        EvaluationResult result = evaluator.evaluate(context(Map.of("posture", 5)));

        assertEquals(1, result.getDimensions().size());
        DimensionScore score = result.getDimensions().get(0);
        assertEquals(Dimension.POSTURE.getKey(), score.getKey());
        assertEquals(100.0, score.getScore());
        assertEquals(IssueLevel.INFO, result.getIssues().get(0).getLevel());
        assertTrue(result.getIssues().get(0).getTitle().contains("自评"));
    }

    @Test
    @DisplayName("自评 1~5 线性折算：1→50、3→75、4→87.5")
    void mapsRatingsLinearly() {
        assertEquals(50.0, score(evaluator.evaluate(context(Map.of("posture", 1)))));
        assertEquals(75.0, score(evaluator.evaluate(context(Map.of("posture", 3)))));
        assertEquals(87.5, score(evaluator.evaluate(context(Map.of("posture", 4)))));
    }

    @Test
    @DisplayName("未填写自评 / 缺少 posture 字段：不产出维度分")
    void skipsWithoutSelfAssessment() {
        assertFalse(evaluator.evaluate(context(null)).evaluated());
        assertFalse(evaluator.evaluate(context(Map.of("volume", 4))).evaluated());
    }

    @Test
    @DisplayName("自评越界：不产出维度分，不静默截断")
    void skipsOutOfRangeRating() {
        assertFalse(evaluator.evaluate(context(Map.of("posture", 0))).evaluated());
        assertFalse(evaluator.evaluate(context(Map.of("posture", 6))).evaluated());
    }

    @Test
    @DisplayName("引擎聚合：有自评时纳入教姿教态，无自评时自动排除")
    void engineIncludesPostureOnlyWhenRated() {
        RuleEvaluator rule = new RuleEvaluator();
        EvaluationEngine engine = new EvaluationEngine(List.of(rule, evaluator));

        EvaluationResult withPosture =
                engine.evaluate(context(Map.of("posture", 4, "volume", 4)));
        EvaluationResult withoutPosture = engine.evaluate(context(null));

        assertTrue(hasPosture(withPosture));
        assertEquals(87.5, postureScore(withPosture));
        assertFalse(hasPosture(withoutPosture), "未填自评时教姿教态不应出现在报告中");
    }

    private static double score(EvaluationResult result) {
        return result.getDimensions().get(0).getScore();
    }

    private static boolean hasPosture(EvaluationResult result) {
        return result.getDimensions().stream()
                .anyMatch(item -> Dimension.POSTURE.getKey().equals(item.getKey()));
    }

    private static double postureScore(EvaluationResult result) {
        return result.getDimensions().stream()
                .filter(item -> Dimension.POSTURE.getKey().equals(item.getKey()))
                .findFirst()
                .orElseThrow()
                .getScore();
    }
}
