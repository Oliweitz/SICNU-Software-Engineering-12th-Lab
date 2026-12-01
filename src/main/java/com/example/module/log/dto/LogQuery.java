package com.example.module.log.dto;

import java.time.LocalDateTime;
import lombok.Data;
import org.springframework.format.annotation.DateTimeFormat;

/** 日志中心查询条件 */
@Data
public class LogQuery {

    /** 日志类型（字典 log_type），空表示不限 */
    private String logType;

    /** 日志级别（字典 log_level），空表示不限 */
    private String logLevel;

    /** 业务模块（字典 log_module），空表示不限 */
    private String module;

    /** 关键字：操作人 / 操作描述 / 请求路径模糊匹配 */
    private String keyword;

    /** 操作人登录名（模糊匹配） */
    private String username;

    /** 实例标识（精确匹配，多实例部署时按节点过滤） */
    private String instanceId;

    /** 是否成功，空表示不限 */
    private Boolean success;

    /** 起始时间（含） */
    @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime startTime;

    /** 结束时间（含） */
    @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime endTime;

    private long pageNum = 1;

    private long pageSize = 10;
}
