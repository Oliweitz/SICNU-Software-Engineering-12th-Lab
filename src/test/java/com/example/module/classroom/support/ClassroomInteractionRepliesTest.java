package com.example.module.classroom.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 虚拟课堂实时互动：虚拟学生回答与纪律提醒文案生成 */
class ClassroomInteractionRepliesTest {

    @Test
    @DisplayName("有提问：回答包含清洗后的提问摘要，且同一输入结果确定")
    void answersWithQuestionTopic() {
        String first = ClassroomInteractionReplies.answerFor(3, " 什么是分数？ ");
        String second = ClassroomInteractionReplies.answerFor(3, "什么是分数");

        assertEquals(first, second);
        assertTrue(first.contains("「什么是分数」"), first);
        assertFalse(first.contains("{q}"), first);
    }

    @Test
    @DisplayName("无提问 / 纯标点：返回通用回答模板")
    void answersWithoutQuestion() {
        String empty = ClassroomInteractionReplies.answerFor(1, null);
        String blank = ClassroomInteractionReplies.answerFor(1, "   ");
        String punctuationOnly = ClassroomInteractionReplies.answerFor(1, "？？！");

        assertEquals(empty, blank);
        assertEquals(empty, punctuationOnly);
        assertTrue(empty.startsWith("老师"), empty);
        assertFalse(empty.contains("{q}"));
    }

    @Test
    @DisplayName("超长提问：摘要截断到 24 字并带省略号")
    void truncatesLongQuestion() {
        String longQuestion = "请同学们仔细观察大屏幕上的这幅情境图并说一说你从中发现了哪些数学信息";
        String answer = ClassroomInteractionReplies.answerFor(2, longQuestion);

        assertTrue(answer.contains("…"), answer);
        assertFalse(answer.contains(longQuestion), "不应嵌入完整长提问");
    }

    @Test
    @DisplayName("不同学生编号会轮换不同回答模板（至少不会永远同一句）")
    void rotatesTemplatesByStudent() {
        String question = "三角形的内角和是多少度";
        long distinct =
                java.util.stream.IntStream.rangeClosed(1, 10)
                        .mapToObj(
                                studentNo ->
                                        ClassroomInteractionReplies.answerFor(studentNo, question))
                        .distinct()
                        .count();
        assertTrue(distinct >= 2, "10 个学生应命中至少 2 种模板，实际 " + distinct);
    }

    @Test
    @DisplayName("纪律提醒：包含学生编号")
    void disciplineMentionsStudent() {
        String message = ClassroomInteractionReplies.disciplineFor(7);

        assertTrue(message.contains("7 号"), message);
        assertTrue(message.contains("认真听讲"), message);
    }
}
