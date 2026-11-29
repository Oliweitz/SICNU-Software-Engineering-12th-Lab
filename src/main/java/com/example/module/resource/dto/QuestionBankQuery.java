package com.example.module.resource.dto;

import lombok.Data;

/** 题库查询条件 */
@Data
public class QuestionBankQuery {

    private String subject;
    private String stage;
    private String type;
    private String keyword;
    private long pageNum = 1;
    private long pageSize = 10;
}
