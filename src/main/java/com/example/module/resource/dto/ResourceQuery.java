package com.example.module.resource.dto;

import lombok.Data;

/** 教学资源查询条件 */
@Data
public class ResourceQuery {

    private String type;
    private String subject;
    private String keyword;
    private long pageNum = 1;
    private long pageSize = 10;
}
