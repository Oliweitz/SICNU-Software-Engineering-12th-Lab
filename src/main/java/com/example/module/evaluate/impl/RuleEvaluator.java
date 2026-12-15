package com.example.module.evaluate.impl;

import com.example.module.evaluate.Dimension;
import com.example.module.evaluate.DimensionScore;
import com.example.module.evaluate.EvaluationResult;
import com.example.module.evaluate.Evaluator;
import com.example.module.evaluate.IssueItem;
import com.example.module.evaluate.IssueLevel;
import com.example.module.evaluate.TrialContext;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * 文本规则评测器：默认实现，零外部依赖、可解释打分（见 docs/技术方案.md 第 6.1/6.2 节）
 *
 * <p>负责五个文本维度：content（教学内容）、expression（教学表达的文本部分）、 interaction（课堂互动）、 board（板书）、time（时间管理）。
 *
 * <p>其中 expression（教学表达）是**多评测器共同贡献**的维度：本评测器贡献口头禅检测与语速估算（权重 60）， 迭代 5 起 {@code AsrEvaluator}
 * 再贡献普通话字错率（权重 40）。ASR 未接入时引擎按剩余权重自动归一化， 教学表达即等于本评测器的文本分——保底逻辑由引擎统一承担，本类无需特判。
 *
 * <p>规则设计（每一项分数都能在报告中解释）：
 *
 * <ul>
 *   <li>教学内容：五环节结构完整度 60% + 知识点覆盖度 40%，篇幅过短额外扣分
 *   <li>教学表达：口头禅密度 60% + 语速落点 40%
 *   <li>课堂互动：提问密度 50% + 鼓励语 30% + 纪律管理 20%
 *   <li>板书呈现：[板书] 标记次数 60% + 板书内容 40%（板书截图存在时，本类权重降为 60，其余 40 由 {@code BoardEvaluator} 的字迹整洁度分贡献）
 *   <li>时间管理：各环节实测时长占比 vs 标准配比（无环节时长数据时不产出该维度）
 * </ul>
 */
@Component
public class RuleEvaluator implements Evaluator {

    /** 教学表达维度内本评测器所占的贡献权重（其余 40 由 AsrEvaluator 的普通话分承担） */
    private static final int EXPRESSION_WEIGHT = 60;

    /** 板书维度内本评测器所占的贡献权重（其余 40 由 BoardEvaluator 的字迹整洁度分承担） */
    private static final int BOARD_WEIGHT = 60;

    /** 五环节及标准时间配比（%） */
    private static final Map<String, Integer> STAGE_RATIOS =
            new LinkedHashMap<>(
                    Map.of(
                            "导入", 10,
                            "新授", 40,
                            "练习", 25,
                            "小结", 10,
                            "作业", 5));

    private static final Pattern FILLER_PATTERN = Pattern.compile("嗯+|啊+|那个|这个|就是|然后|对吧");

    private static final Pattern QUESTION_PATTERN = Pattern.compile("[？?]");

    private static final Pattern ENCOURAGE_PATTERN =
            Pattern.compile("很好|真好|很棒|你真棒|不错|精彩|勇敢|请|谁|想一想|试试|大家|同学们");

    private static final Pattern DISCIPLINE_PATTERN = Pattern.compile("安静|注意|坐好|看黑板|听讲|认真");

    private static final Pattern MARKER_PATTERN = Pattern.compile("\\[[^]]+]");

    private static final Pattern BOARD_PATTERN = Pattern.compile("\\[板书]\\s*([^\\n]*)");

    @Override
    public Map<Dimension, Integer> contributions() {
        return Map.of(
                Dimension.CONTENT, 100,
                Dimension.EXPRESSION, EXPRESSION_WEIGHT,
                Dimension.INTERACTION, 100,
                Dimension.BOARD, BOARD_WEIGHT,
                Dimension.TIME, 100);
    }

    @Override
    public EvaluationResult evaluate(TrialContext ctx) {
        List<DimensionScore> dimensions = new ArrayList<>();
        List<IssueItem> issues = new ArrayList<>();

        String script = ctx.getScriptText() == null ? "" : ctx.getScriptText();
        int plainChars = plainCharCount(script);

        dimensions.add(contentDimension(script, plainChars, ctx.getKnowledgePoints(), issues));
        dimensions.add(expressionDimension(script, ctx.getDurationSeconds(), issues));
        dimensions.add(interactionDimension(script, issues));
        dimensions.add(boardDimension(script, issues));

        DimensionScore time = timeDimension(ctx.getStageTimes(), issues);
        if (time != null) {
            dimensions.add(time);
        }

        return EvaluationResult.builder()
                .totalScore(0)
                .dimensions(dimensions)
                .issues(issues)
                .build();
    }

    private DimensionScore contentDimension(
            String script, int plainChars, List<String> knowledgePoints, List<IssueItem> issues) {
        List<String> stages = List.of("导入", "新授", "练习", "小结", "作业");
        List<String> missing = new ArrayList<>();
        int present = 0;
        for (String stage : stages) {
            if (script.contains("[" + stage + "]")
                    || script.contains(stage + "：")
                    || script.contains(stage + ":")) {
                present++;
            } else {
                missing.add(stage);
            }
        }
        double structureScore = present * 100.0 / stages.size();

        double coverageScore;
        if (knowledgePoints == null || knowledgePoints.isEmpty()) {
            coverageScore = 70;
        } else {
            long hit = knowledgePoints.stream().filter(script::contains).count();
            coverageScore = hit * 100.0 / knowledgePoints.size();
            if (coverageScore < 60) {
                issues.add(
                        issue(
                                Dimension.CONTENT,
                                IssueLevel.WARN,
                                "知识点覆盖不足",
                                "评分标准中的 " + knowledgePoints.size() + " 个知识点命中 " + hit + " 个",
                                "建议在新授与练习环节显式讲解并提问巩固未覆盖的知识点："
                                        + uncovered(script, knowledgePoints)));
            }
        }

        double score = 0.6 * structureScore + 0.4 * coverageScore;
        if (plainChars < 300) {
            score -= 10;
            issues.add(
                    issue(
                            Dimension.CONTENT,
                            IssueLevel.WARN,
                            "试讲稿篇幅偏短",
                            "正文约 " + plainChars + " 字，低于 300 字的完整试讲参考线",
                            "建议补充导入情境、新授讲解、练习反馈与课堂小结，保证五环节完整。"));
        }
        if (!missing.isEmpty()) {
            issues.add(
                    issue(
                            Dimension.CONTENT,
                            IssueLevel.WARN,
                            "教学环节不完整",
                            "缺少环节标记：" + String.join("、", missing),
                            "请使用 [导入] [新授] [练习] [小结] [作业] 标记各环节，便于结构评测。"));
        }
        return dimension(Dimension.CONTENT, score);
    }

    private DimensionScore expressionDimension(
            String script, Integer durationSeconds, List<IssueItem> issues) {
        Matcher fillerMatcher = FILLER_PATTERN.matcher(script);
        int fillerCount = 0;
        while (fillerMatcher.find()) {
            fillerCount++;
        }
        double fillerScore = Math.max(0, 100 - fillerCount * 4.0);

        double speedScore;
        int charsPerMinute = 0;
        if (durationSeconds != null && durationSeconds > 0) {
            charsPerMinute = (int) Math.round(plainCharCount(script) * 60.0 / durationSeconds);
            if (charsPerMinute >= 200 && charsPerMinute <= 260) {
                speedScore = 100;
            } else if (charsPerMinute >= 160 && charsPerMinute < 200) {
                speedScore = 85;
            } else if (charsPerMinute > 260 && charsPerMinute <= 300) {
                speedScore = 80;
            } else if (charsPerMinute >= 120 && charsPerMinute < 160) {
                speedScore = 65;
            } else if (charsPerMinute > 300) {
                speedScore = 50;
            } else {
                speedScore = 40;
            }
            if (charsPerMinute < 160 || charsPerMinute > 300) {
                issues.add(
                        issue(
                                Dimension.EXPRESSION,
                                IssueLevel.WARN,
                                "语速偏离参考区间",
                                "估算语速约 " + charsPerMinute + " 字/分，建议 200~260 字/分",
                                "可适当调整停顿与段落密度，使讲解节奏更接近真实课堂。"));
            }
        } else {
            speedScore = 70;
            issues.add(
                    issue(
                            Dimension.EXPRESSION,
                            IssueLevel.INFO,
                            "缺少时长数据",
                            "未填写实际时长，语速只按默认分估算",
                            "提交时填写实际试讲时长，可获得更准确的语速评价。"));
        }

        if (fillerCount > 5) {
            issues.add(
                    issue(
                            Dimension.EXPRESSION,
                            fillerCount > 15 ? IssueLevel.ERROR : IssueLevel.WARN,
                            "口头禅偏多",
                            "检测到 " + fillerCount + " 处口头禅（嗯 / 那个 / 就是 / 然后等）",
                            "建议放慢语速，用短暂停顿替代口头禅，重点句提前设计表达。"));
        }
        return dimension(Dimension.EXPRESSION, 0.6 * fillerScore + 0.4 * speedScore);
    }

    private DimensionScore interactionDimension(String script, List<IssueItem> issues) {
        int questionCount = countMatches(QUESTION_PATTERN, script);
        int encourageCount = countMatches(ENCOURAGE_PATTERN, script);
        int disciplineCount = countMatches(DISCIPLINE_PATTERN, script);

        double questionScore = Math.min(100, questionCount * 20.0);
        double encourageScore = Math.min(100, encourageCount * 10.0);
        double disciplineScore = Math.min(100, 50 + disciplineCount * 12.5);

        if (questionCount < 2) {
            issues.add(
                    issue(
                            Dimension.INTERACTION,
                            IssueLevel.WARN,
                            "课堂提问偏少",
                            "全文仅检测到 " + questionCount + " 处问句",
                            "建议在新授与练习环节设计 3~5 个递进式问题，增加学生参与度。"));
        }
        if (encourageCount == 0) {
            issues.add(
                    issue(
                            Dimension.INTERACTION,
                            IssueLevel.WARN,
                            "缺少鼓励性评价",
                            "未检测到「很好 / 很棒 / 请 / 谁 / 想一想」等互动用语",
                            "学生回答后及时给予具体表扬，并引导全班补充或纠正。"));
        }
        if (disciplineCount == 0) {
            issues.add(
                    issue(
                            Dimension.INTERACTION,
                            IssueLevel.INFO,
                            "未体现课堂管理",
                            "未检测到纪律管理用语",
                            "可在小组活动或练习环节加入「注意看黑板」「请坐好」等课堂管理提示。"));
        }
        return dimension(
                Dimension.INTERACTION,
                0.5 * questionScore + 0.3 * encourageScore + 0.2 * disciplineScore);
    }

    private DimensionScore boardDimension(String script, List<IssueItem> issues) {
        Matcher matcher = BOARD_PATTERN.matcher(script);
        int boardCount = 0;
        int withContent = 0;
        while (matcher.find()) {
            boardCount++;
            if (!matcher.group(1).isBlank()) {
                withContent++;
            }
        }
        double markerScore;
        if (boardCount == 0) {
            markerScore = 20;
        } else if (boardCount <= 2) {
            markerScore = 75;
        } else if (boardCount <= 5) {
            markerScore = 100;
        } else {
            markerScore = 80;
        }
        double contentScore = boardCount == 0 ? 0 : withContent * 100.0 / boardCount;
        if (boardCount == 0) {
            issues.add(
                    issue(
                            Dimension.BOARD,
                            IssueLevel.WARN,
                            "未设计板书",
                            "试讲稿中没有 [板书] 标记",
                            "建议在课题、知识框架或关键例题处加入 [板书] 标记与板书内容。"));
        } else if (withContent < boardCount) {
            issues.add(
                    issue(
                            Dimension.BOARD,
                            IssueLevel.INFO,
                            "板书内容不完整",
                            boardCount + " 处 [板书] 标记中 " + withContent + " 处写明了板书内容",
                            "在 [板书] 后补充具体文字或图示说明，便于复盘板书设计。"));
        }
        return dimension(Dimension.BOARD, 0.6 * markerScore + 0.4 * contentScore);
    }

    /** 时间维度：无环节时长数据时返回 null，引擎按「未评测」处理，不记 0 分 */
    private DimensionScore timeDimension(Map<String, Integer> stageTimes, List<IssueItem> issues) {
        if (stageTimes == null || stageTimes.isEmpty()) {
            return null;
        }
        Map<String, Integer> actual = new LinkedHashMap<>();
        for (String stage : STAGE_RATIOS.keySet()) {
            actual.put(stage, 0);
        }
        int total = 0;
        for (Map.Entry<String, Integer> entry : stageTimes.entrySet()) {
            Integer seconds = entry.getValue();
            if (seconds == null || seconds < 0) {
                continue;
            }
            total += seconds;
            for (String stage : STAGE_RATIOS.keySet()) {
                if (entry.getKey() != null && entry.getKey().contains(stage)) {
                    actual.merge(stage, seconds, Integer::sum);
                    break;
                }
            }
        }
        if (total <= 0) {
            return null;
        }

        double deviation = 0;
        List<String> offStages = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : STAGE_RATIOS.entrySet()) {
            double actualRatio = actual.get(entry.getKey()) * 1.0 / total;
            double expectedRatio = entry.getValue() / 100.0;
            double diff = Math.abs(actualRatio - expectedRatio);
            deviation += diff;
            if (diff > 0.12) {
                offStages.add(
                        entry.getKey()
                                + "实测 "
                                + Math.round(actualRatio * 100)
                                + "%，建议 "
                                + entry.getValue()
                                + "%");
            }
        }
        double score = Math.max(0, Math.min(100, 100 - deviation * 150));
        if (!offStages.isEmpty()) {
            issues.add(
                    issue(
                            Dimension.TIME,
                            deviation > 0.3 ? IssueLevel.WARN : IssueLevel.INFO,
                            "环节时间分配偏离标准",
                            String.join("；", offStages),
                            "标准配比：导入 10% / 新授 40% / 练习 25% / 小结 10% / 作业 5%，可据此压缩或补充环节。"));
        }
        return dimension(Dimension.TIME, score);
    }

    private DimensionScore dimension(Dimension dimension, double score) {
        return DimensionScore.builder()
                .key(dimension.getKey())
                .name(dimension.getName())
                .score(Math.round(Math.max(0, Math.min(100, score)) * 10) / 10.0)
                .weight(0)
                .build();
    }

    private IssueItem issue(
            Dimension dimension, IssueLevel level, String title, String detail, String suggestion) {
        return IssueItem.builder()
                .dimension(dimension.getKey())
                .level(level)
                .title(title)
                .detail(detail)
                .suggestion(suggestion)
                .build();
    }

    private int plainCharCount(String script) {
        return MARKER_PATTERN.matcher(script).replaceAll("").replaceAll("\\s", "").length();
    }

    private int countMatches(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        int count = 0;
        while (matcher.find()) {
            count++;
        }
        return count;
    }

    private String uncovered(String script, List<String> knowledgePoints) {
        List<String> missing =
                knowledgePoints.stream().filter(point -> !script.contains(point)).toList();
        return missing.isEmpty() ? "无" : String.join("、", missing);
    }
}
