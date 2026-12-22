package com.example.module.stats.support;

import com.example.module.resource.entity.QuestionBank;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 按薄弱维度匹配题库题目（纯计算，便于单测）
 *
 * <p>匹配策略：
 *
 * <ol>
 *   <li>按维度映射优先题型：课堂互动对应结构化面试题（STRUCTURED），其余维度对应试讲题（TRIAL）；
 *   <li>同题型内优先命中该维度关键词（如「板书」「结构化」「教态」）的题目；
 *   <li>每个薄弱维度最多推荐 {@link #PER_WEAKNESS_LIMIT} 题，避免最弱维度占满全部推荐位；
 *   <li>不足上限时以同专业剩余题目补足，推荐理由标明「备选练习」。
 * </ol>
 */
public final class WeaknessQuestionMatcher {

    /*
     * 代码导读（题库匹配）：
     * - 优先题型由维度 key 映射：课堂互动 → 结构化面试题，其余 → 试讲题；
     * - 同题型内按推荐关键词命中数排序；每个薄弱维度最多 2 题，总上限 5 题，并按题目去重；
     * - 候选池由 StatsServiceImpl 先按专业过滤、空则回退全库；匹配器本身不再查库；
     * - 纯函数、无 IO，便于验证题型优先级、关键词排序、配额与去重规则。
     */
    /** 单次最多推荐的题目数 */
    public static final int MAX_RECOMMENDATIONS = 5;

    /** 每个薄弱维度优先占用的推荐位 */
    private static final int PER_WEAKNESS_LIMIT = 2;

    /** 维度 → 优先题目类型（字典 question_type） */
    private static final Map<String, String> PREFERRED_TYPE =
            Map.of(
                    "content", "TRIAL",
                    "expression", "TRIAL",
                    "posture", "TRIAL",
                    "interaction", "STRUCTURED",
                    "board", "TRIAL",
                    "time", "TRIAL");

    /** 维度 → 排序用关键词（命中题目内容或答题要点） */
    private static final Map<String, List<String>> KEYWORDS =
            Map.of(
                    "content", List.of("试讲", "环节", "知识点", "教学目标"),
                    "expression", List.of("试讲", "朗读", "表达", "语言"),
                    "posture", List.of("试讲", "教态", "站姿", "教姿"),
                    "interaction", List.of("结构化", "互动", "提问", "课堂", "学生"),
                    "board", List.of("板书", "试讲"),
                    "time", List.of("试讲", "时间", "环节"));

    private WeaknessQuestionMatcher() {}

    /** 维度对应的优先题目类型 */
    public static String preferredType(String dimensionKey) {
        return PREFERRED_TYPE.getOrDefault(dimensionKey, "TRIAL");
    }

    /**
     * 匹配结果
     *
     * @param question 推荐题目
     * @param reason 面向学生的推荐理由（含薄弱维度名与匹配说明）
     */
    public record Matched(QuestionBank question, String reason) {}

    /**
     * 按薄弱维度从候选题目中挑选推荐项
     *
     * @param weaknesses 薄弱维度（已按分数升序）
     * @param pool 候选题目（通常为学生专业对应题库）
     * @param limit 最多返回条数（不超过 {@link #MAX_RECOMMENDATIONS}）
     * @return 去重后的推荐列表
     */
    public static List<Matched> match(
            List<WeaknessAdvisor.Weakness> weaknesses, List<QuestionBank> pool, int limit) {
        if (weaknesses == null
                || weaknesses.isEmpty()
                || pool == null
                || pool.isEmpty()
                || limit <= 0) {
            return List.of();
        }
        int max = Math.min(limit, MAX_RECOMMENDATIONS);
        Map<Long, Matched> selected = new LinkedHashMap<>();
        for (WeaknessAdvisor.Weakness weakness : weaknesses) {
            if (selected.size() >= max) {
                break;
            }
            List<QuestionBank> candidates = new ArrayList<>();
            for (QuestionBank question : pool) {
                if (question != null
                        && question.getId() != null
                        && !selected.containsKey(question.getId())) {
                    candidates.add(question);
                }
            }
            String preferred = preferredType(weakness.key());
            List<QuestionBank> typed =
                    candidates.stream()
                            .filter(candidate -> preferred.equals(candidate.getType()))
                            .toList();
            List<QuestionBank> usable = typed.isEmpty() ? candidates : typed;
            List<String> keywords = KEYWORDS.getOrDefault(weakness.key(), List.of());
            List<Scored> scored = new ArrayList<>();
            for (QuestionBank question : usable) {
                scored.add(new Scored(question, keywordHits(question, keywords)));
            }
            scored.sort(
                    Comparator.comparingInt(
                                    (Scored scoredQuestion) -> -scoredQuestion.hits().size())
                            .thenComparing(scoredQuestion -> scoredQuestion.question().getId()));
            int taken = 0;
            for (Scored item : scored) {
                if (selected.size() >= max || taken >= PER_WEAKNESS_LIMIT) {
                    break;
                }
                String note;
                if (!item.hits().isEmpty()) {
                    note = "关键词命中「" + String.join("、", item.hits()) + "」";
                } else if (!typed.isEmpty()) {
                    note = "同类题型专项练习";
                } else {
                    note = "备选练习";
                }
                selected.put(
                        item.question().getId(),
                        new Matched(
                                item.question(),
                                "针对薄弱维度「" + weakness.name() + "」推荐（" + note + "）"));
                taken++;
            }
        }
        if (selected.size() < max) {
            WeaknessAdvisor.Weakness top = weaknesses.get(0);
            pool.stream()
                    .filter(
                            candidate ->
                                    candidate != null
                                            && candidate.getId() != null
                                            && !selected.containsKey(candidate.getId()))
                    .sorted(Comparator.comparing(QuestionBank::getId))
                    .limit(max - selected.size())
                    .forEach(
                            candidate ->
                                    selected.put(
                                            candidate.getId(),
                                            new Matched(
                                                    candidate,
                                                    "针对薄弱维度「" + top.name() + "」推荐（备选练习）")));
        }
        return new ArrayList<>(selected.values());
    }

    private static List<String> keywordHits(QuestionBank question, List<String> keywords) {
        String text =
                (question.getContent() == null ? "" : question.getContent())
                        + " "
                        + (question.getAnswerHint() == null ? "" : question.getAnswerHint());
        List<String> hits = new ArrayList<>();
        for (String keyword : keywords) {
            if (text.contains(keyword)) {
                hits.add(keyword);
            }
        }
        return hits;
    }

    private record Scored(QuestionBank question, List<String> hits) {}
}
