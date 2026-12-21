package com.example.module.search.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 全文检索结果条目 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SearchItemVO {

    /** 文档 id：question:1 / resource:2 */
    private String id;

    /** QUESTION / RESOURCE */
    private String bizType;

    private Long bizId;

    private String title;

    /** 服务端生成的纯文本摘要（不返回 HTML，前端按文本渲染避免 XSS） */
    private String snippet;

    private String subject;

    private String stage;

    /** 题库=question_type，资源=resource_type */
    private String category;

    /** 相关度得分（ES 命中时返回；数据库降级时为 null） */
    private Double score;

    /** 更新时间（毫秒时间戳，用于排序展示） */
    private Long updatedAtMillis;

    /** 更新时间（yyyy-MM-dd HH:mm:ss） */
    private String updatedAt;
}
