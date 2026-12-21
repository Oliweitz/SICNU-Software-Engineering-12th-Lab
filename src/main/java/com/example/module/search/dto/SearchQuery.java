package com.example.module.search.dto;

import lombok.Data;

/** 全文检索查询条件（GET /api/v1/search） */
@Data
public class SearchQuery {

    /** 关键词（空串表示按过滤条件浏览全部） */
    private String keyword;

    /** 业务类型：QUESTION / RESOURCE；为空表示全部 */
    private String bizType;

    /** 学科字典码（精确过滤） */
    private String subject;

    /** 学段字典码（精确过滤） */
    private String stage;

    /** 细分类别：题库=question_type，资源=resource_type（精确过滤） */
    private String category;

    /** 每页条数（默认 10，上限见 app.search.max-page-size） */
    private Integer pageSize;

    /** search_after 游标（上一页响应返回的 searchAfter，不透明字符串；首页不传） */
    private String searchAfter;
}
