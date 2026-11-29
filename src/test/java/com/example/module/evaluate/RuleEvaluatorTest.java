package com.example.module.evaluate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.module.evaluate.impl.RuleEvaluator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 规则评测器单元测试：验证五维产出、时间维度缺失与问题建议生成 */
class RuleEvaluatorTest {

    private final RuleEvaluator evaluator = new RuleEvaluator();

    private static final String FULL_SCRIPT =
            """
            [导入] 同学们，今天老师带来了一块月饼，我们把它平均分成两份，每份是多少呢？
            [新授] 把一个月饼平均分成两份，每份就是它的二分之一，写作 1/2。分数单位表示其中的一份。
            同学们想一想，如果把月饼平均分成四份，每份是它的几分之一？请大家试着说一说。
            [板书] 分数的初步认识 平均分 1/2 分数单位
            [练习] 请同学们完成课本第 3 页的练习，谁愿意上来写一写？很好，你真棒！
            [小结] 今天我们认识了平均分和分数单位，大家表现得不错。
            [作业] 课后完成练习册第 1 页，注意书写工整。
            """;

    @Test
    @DisplayName("完整试讲稿：产出五个文本维度并包含时间维度")
    void evaluatesFullScript() {
        TrialContext context =
                TrialContext.builder()
                        .taskId(1L)
                        .scriptText(FULL_SCRIPT)
                        .knowledgePoints(List.of("平均分", "分数单位"))
                        .stageTimes(Map.of("导入", 60, "新授", 240, "练习", 150, "小结", 60, "作业", 30))
                        .durationSeconds(540)
                        .build();

        EvaluationResult result = evaluator.evaluate(context);

        assertTrue(result.evaluated());
        assertEquals(5, result.getDimensions().size());
        Map<String, Double> scores =
                result.getDimensions().stream()
                        .collect(
                                java.util.stream.Collectors.toMap(
                                        DimensionScore::getKey, DimensionScore::getScore));
        assertTrue(scores.containsKey("content"));
        assertTrue(scores.containsKey("expression"));
        assertTrue(scores.containsKey("interaction"));
        assertTrue(scores.containsKey("board"));
        assertTrue(scores.containsKey("time"));
        scores.values().forEach(score -> assertTrue(score >= 0 && score <= 100, "分数越界：" + score));
        assertNotNull(result.getIssues());
    }

    @Test
    @DisplayName("无环节时长：不产出时间维度（由引擎按未评测处理，不记 0 分）")
    void skipsTimeWithoutStageData() {
        TrialContext context = TrialContext.builder().taskId(1L).scriptText(FULL_SCRIPT).build();

        EvaluationResult result = evaluator.evaluate(context);

        Optional<DimensionScore> time =
                result.getDimensions().stream()
                        .filter(item -> Dimension.TIME.getKey().equals(item.getKey()))
                        .findFirst();
        assertTrue(time.isEmpty());
        assertEquals(4, result.getDimensions().size());
    }

    @Test
    @DisplayName("空稿：教学内容给低分并生成环节缺失问题")
    void flagsEmptyScript() {
        EvaluationResult result = evaluator.evaluate(TrialContext.builder().scriptText("").build());

        assertTrue(result.evaluated());
        DimensionScore content =
                result.getDimensions().stream()
                        .filter(item -> Dimension.CONTENT.getKey().equals(item.getKey()))
                        .findFirst()
                        .orElseThrow();
        assertTrue(content.getScore() < 60);
        assertTrue(
                result.getIssues().stream()
                        .anyMatch(issue -> issue.getTitle().contains("教学环节不完整")));
        assertFalse(result.getIssues().isEmpty());
    }
}
