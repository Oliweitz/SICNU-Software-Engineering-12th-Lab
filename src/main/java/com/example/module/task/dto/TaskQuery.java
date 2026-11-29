package com.example.module.task.dto;

import lombok.Data;

/** 任务列表查询条件 */
@Data
public class TaskQuery {

    private String keyword;
    private Long clazzId;
    private String status;
    private long pageNum = 1;
    private long pageSize = 10;
}
