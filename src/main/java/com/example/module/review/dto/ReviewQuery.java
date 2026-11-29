package com.example.module.review.dto;

import lombok.Data;

/** 批阅列表查询条件 */
@Data
public class ReviewQuery {

    private Long trialId;
    private Long taskId;
    private long pageNum = 1;
    private long pageSize = 10;
}
