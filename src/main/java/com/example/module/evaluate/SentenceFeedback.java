package com.example.module.evaluate;

/**
 * 逐句建议（技术方案 §2.5 5.5；同时承载 5.4「示范片段」的示范话术）
 *
 * @param index 句序号（从 1 开始）
 * @param stage 所属教学环节（导入 / 新授 / 练习 / 小结 / 作业 / 全文）
 * @param text 原句
 * @param level 级别：INFO / WARN / ERROR；无问题时为 INFO
 * @param issue 问题描述；表达正常时为空串
 * @param suggestion 针对该句的改进建议
 * @param demoText 示范话术（前端用浏览器语音合成朗读，作为示范片段）
 */
public record SentenceFeedback(
        int index,
        String stage,
        String text,
        String level,
        String issue,
        String suggestion,
        String demoText) {}
