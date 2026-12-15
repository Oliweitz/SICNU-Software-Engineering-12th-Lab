package com.example.module.evaluate.impl;

import com.example.module.evaluate.Dimension;
import com.example.module.evaluate.DimensionScore;
import com.example.module.evaluate.EvaluationResult;
import com.example.module.evaluate.Evaluator;
import com.example.module.evaluate.IssueItem;
import com.example.module.evaluate.IssueLevel;
import com.example.module.evaluate.TrialContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * 板书字迹整洁度评测器（技术方案 §2.5 4.5）
 *
 * <p>与 {@code RuleEvaluator} 共同贡献板书维度：规则评测负责「有没有设计板书、板书内容是否写全」（权重 60）， 本评测器负责「字迹是否工整、画面是否整齐」（权重
 * 40）。学生未上传板书截图时本评测器返回空结果，引擎按剩余权重自动归一化，板书维度回退为纯规则分。
 */
@Component
public class BoardEvaluator implements Evaluator {

    /** 板书维度内本评测器所占的贡献权重（其余 60 由 RuleEvaluator 的板书结构分承担） */
    private static final int BOARD_WEIGHT = 40;

    @Override
    public Map<Dimension, Integer> contributions() {
        return Map.of(Dimension.BOARD, BOARD_WEIGHT);
    }

    @Override
    public EvaluationResult evaluate(TrialContext ctx) {
        Map<String, Double> metrics = ctx.getBoardMetrics();
        if (metrics == null || metrics.get("score") == null) {
            // 未上传板书截图或图片无法解码：不产出板书分，交给规则分兜底
            return EvaluationResult.empty();
        }

        double score = clamp(metrics.get("score"));
        double inkRatio = metrics.getOrDefault("inkRatio", 0.0);
        double sharpScore = metrics.getOrDefault("sharpScore", 100.0);
        double alignScore = metrics.getOrDefault("alignScore", 100.0);

        List<IssueItem> issues = new ArrayList<>();
        if (score < 60) {
            issues.add(
                    issue(
                            IssueLevel.WARN,
                            "板书字迹整洁度偏低",
                            "板书截图整洁度 "
                                    + fmt(score)
                                    + " 分（清晰度 "
                                    + fmt(sharpScore)
                                    + " / 内容占比 "
                                    + fmt(inkRatio * 100)
                                    + "% / 行整齐度 "
                                    + fmt(alignScore)
                                    + "）",
                            "建议板书分区域书写、保持行距均匀，拍摄时正对白板并保证光线充足、画面清晰。"));
        } else if (inkRatio < 0.03) {
            issues.add(
                    issue(
                            IssueLevel.INFO,
                            "板书内容偏少",
                            "截图墨迹占比仅 " + fmt(inkRatio * 100) + "%，画面大面积留白",
                            "建议补充课题、知识框架与关键结论，让板书成为讲解的结构化提纲。"));
        }
        if (sharpScore < 60) {
            issues.add(
                    issue(
                            IssueLevel.INFO,
                            "板书截图偏模糊",
                            "清晰度得分 " + fmt(sharpScore) + "，可能存在对焦不准、手抖或光线不足",
                            "重新拍摄时保持手机稳定、正对板书，避免逆光与阴影遮挡。"));
        }

        DimensionScore dimension =
                DimensionScore.builder()
                        .key(Dimension.BOARD.getKey())
                        .name(Dimension.BOARD.getName())
                        .score(round1(score))
                        .weight(0)
                        .build();
        return EvaluationResult.builder()
                .totalScore(0)
                .dimensions(List.of(dimension))
                .issues(issues)
                .mediaAnalysis(Map.of("board", metrics))
                .build();
    }

    private IssueItem issue(IssueLevel level, String title, String detail, String suggestion) {
        return IssueItem.builder()
                .dimension(Dimension.BOARD.getKey())
                .level(level)
                .title(title)
                .detail(detail)
                .suggestion(suggestion)
                .build();
    }

    private static double clamp(double value) {
        return Math.max(0, Math.min(100, value));
    }

    private static double round1(double value) {
        return Math.round(value * 10) / 10.0;
    }

    private static String fmt(double value) {
        return String.valueOf(Math.round(value * 10) / 10.0);
    }
}
