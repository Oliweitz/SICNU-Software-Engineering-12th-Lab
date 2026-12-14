package com.example.module.stats.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.module.resource.entity.QuestionBank;
import com.example.module.stats.support.WeaknessAdvisor.Weakness;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 薄弱维度 → 题库推荐匹配 */
class WeaknessQuestionMatcherTest {

    @Test
    @DisplayName("课堂互动薄弱优先匹配结构化面试题，其余维度优先匹配试讲题")
    void prefersQuestionTypeByDimension() {
        assertEquals("STRUCTURED", WeaknessQuestionMatcher.preferredType("interaction"));
        assertEquals("TRIAL", WeaknessQuestionMatcher.preferredType("content"));
        assertEquals("TRIAL", WeaknessQuestionMatcher.preferredType("unknown"));

        List<QuestionBank> pool =
                List.of(
                        question(1L, "TRIAL", "试讲题目：《分数的初步认识》"),
                        question(2L, "STRUCTURED", "结构化面试：学生当众指出板书错误怎么办？"));
        List<Weakness> weaknesses = List.of(new Weakness("interaction", "课堂互动", 70.0, "互动偏少"));

        List<WeaknessQuestionMatcher.Matched> matched =
                WeaknessQuestionMatcher.match(weaknesses, pool, 5);

        assertEquals(2, matched.size());
        assertEquals(2L, matched.get(0).question().getId());
        assertTrue(matched.get(0).reason().contains("课堂互动"), matched.get(0).reason());
        assertTrue(matched.get(0).reason().contains("关键词命中"), matched.get(0).reason());
    }

    @Test
    @DisplayName("每个薄弱维度优先占 2 个推荐位，不足上限用剩余题目补足且不重复")
    void limitsPerWeaknessAndFillsRest() {
        List<QuestionBank> pool =
                List.of(
                        question(1L, "TRIAL", "试讲题目：板书设计"),
                        question(2L, "TRIAL", "试讲题目：课堂提问"),
                        question(3L, "TRIAL", "试讲题目：分数认识"),
                        question(4L, "STRUCTURED", "结构化面试：如何组织课堂互动？"));
        List<Weakness> weaknesses =
                List.of(
                        new Weakness("board", "板书呈现", 60.0, "板书待提高"),
                        new Weakness("interaction", "课堂互动", 72.0, "互动待提高"));

        List<WeaknessQuestionMatcher.Matched> matched =
                WeaknessQuestionMatcher.match(weaknesses, pool, 5);

        assertEquals(4, matched.size());
        assertEquals(4, matched.stream().map(m -> m.question().getId()).distinct().count());
        assertEquals(1L, matched.get(0).question().getId());
        assertTrue(matched.get(2).reason().contains("课堂互动"), matched.get(2).reason());
        assertTrue(matched.get(3).reason().contains("备选练习"), matched.get(3).reason());
    }

    @Test
    @DisplayName("空输入或不匹配时安全返回空列表")
    void handlesEmptyInputs() {
        assertTrue(
                WeaknessQuestionMatcher.match(List.of(), List.of(question(1L, "TRIAL", "x")), 5)
                        .isEmpty());
        assertTrue(
                WeaknessQuestionMatcher.match(
                                List.of(new Weakness("content", "教学内容", 60.0, "x")), List.of(), 5)
                        .isEmpty());
    }

    private QuestionBank question(Long id, String type, String content) {
        QuestionBank question = new QuestionBank();
        question.setId(id);
        question.setType(type);
        question.setSubject("MATH");
        question.setStage("PRIMARY");
        question.setContent(content);
        return question;
    }
}
