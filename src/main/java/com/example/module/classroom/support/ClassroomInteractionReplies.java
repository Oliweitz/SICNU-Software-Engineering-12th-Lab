package com.example.module.classroom.support;

import java.util.List;

/**
 * 虚拟课堂实时互动（请学生回答 / 纪律提醒）的回复内容生成（纯函数，便于单测）
 *
 * <p>教师端通过 WebSocket 发送 {@code CALL_ON_STUDENT} / {@code DISCIPLINE} 后，由 {@code
 * ClassroomWebSocketHandler} 调用本类生成虚拟学生的回答或纪律提醒文案并广播。
 */
public final class ClassroomInteractionReplies {

    /** 虚拟学生回答模板，{q} 为教师提问摘要 */
    private static final List<String> ANSWER_TEMPLATES =
            List.of(
                    "关于「{q}」，我是这样想的：先回忆刚才讲过的例子，再一步一步推导，就能找到规律。",
                    "我觉得「{q}」的关键是先看清条件，再画图或举例验证，这样不容易出错。",
                    "我有补充：「{q}」可以联系生活里的例子来理解，这样印象更深、也更容易记住。",
                    "我试着回答：「{q}」要先找出已知信息，再看问题问的是什么，最后一步一步解决。",
                    "老师，我补充一点：「{q}」还可以联系今天学过的知识，举一反三，这样掌握得更牢。");

    private static final String DEFAULT_ANSWER = "老师，我来说说我的想法：先把题目里的条件读清楚，再试着用今天学的方法想一想。";

    private static final String DISCIPLINE_TEMPLATE = "教师提醒 %d 号同学：请收起小动作，认真听讲、看黑板。";

    /** 提问摘要最大长度（过长截断） */
    private static final int MAX_TOPIC_LENGTH = 24;

    private static final String TRIM_PUNCTUATION =
            "^[\\p{Punct}，。！？；：、“”‘’（）《》\\s]+|[\\p{Punct}，。！？；：、“”‘’（）《》\\s]+$";

    private ClassroomInteractionReplies() {}

    /**
     * 生成某位虚拟学生的回答
     *
     * @param studentNo 学生编号（从 1 开始）
     * @param question 教师提问（可空；过长会截断摘要嵌入回答）
     * @return 非空回答文本；同一学生 + 同一提问结果确定（便于测试）
     */
    public static String answerFor(int studentNo, String question) {
        String topic = summarize(question);
        if (topic.isEmpty()) {
            return DEFAULT_ANSWER;
        }
        int index = Math.floorMod(studentNo * 31 + topic.hashCode(), ANSWER_TEMPLATES.size());
        return ANSWER_TEMPLATES.get(index).replace("{q}", topic);
    }

    /** 纪律提醒文案 */
    public static String disciplineFor(int studentNo) {
        return String.format(DISCIPLINE_TEMPLATE, studentNo);
    }

    /** 提问摘要：压缩空白、去掉首尾标点，超长截断 */
    static String summarize(String question) {
        if (question == null) {
            return "";
        }
        String cleaned = question.replaceAll("\\s+", " ").trim();
        cleaned = cleaned.replaceAll(TRIM_PUNCTUATION, "").trim();
        if (cleaned.isEmpty()) {
            return "";
        }
        if (cleaned.length() > MAX_TOPIC_LENGTH) {
            return cleaned.substring(0, MAX_TOPIC_LENGTH) + "…";
        }
        return cleaned;
    }
}
