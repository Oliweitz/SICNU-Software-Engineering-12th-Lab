package com.example.module.stats.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 薄弱项推荐题库条目（技术方案 §2.5 9.2） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RecommendedQuestionVO {

    private Long id;

    /** 学科（字典 subject 的取值码） */
    private String subject;

    /** 学段（字典 stage 的取值码） */
    private String stage;

    /** 题目类型（字典 question_type：TRIAL / STRUCTURED / REAL） */
    private String type;

    /** 题目内容 */
    private String content;

    /** 推荐理由（挂到哪个薄弱维度） */
    private String reason;
}
