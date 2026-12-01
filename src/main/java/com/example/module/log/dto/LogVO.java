package com.example.module.log.dto;

import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 日志中心列表 / 详情视图 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LogVO {

    private Long id;
    private String logType;
    private String logLevel;
    private String module;
    private String action;
    private String traceId;
    private String instanceId;
    private Long userId;
    private String username;
    private String ip;
    private String method;
    private String uri;
    private String params;
    private Integer httpStatus;
    private Integer resultCode;
    private Boolean success;
    private Integer durationMs;
    private String errorMessage;
    private String userAgent;
    private LocalDateTime createdAt;
}
