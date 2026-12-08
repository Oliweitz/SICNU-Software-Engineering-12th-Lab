package com.example.module.log.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 系统日志实体（sys_log 表，见 docs/init.sql 第 5.3 节第 20 张表）
 *
 * <p>日志仅追加、不修改：本表没有 updated_at / deleted，禁止更新与逻辑删除。 记录内容为「常见日志组织形式」：时间、级别、类型、模块、操作人、IP、请求、耗时、结果、异常。
 */
@Data
@TableName("sys_log")
public class SysLog {

    /** 主键 */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 日志事件唯一标识（Redis Streams 至少一次投递下的幂等键，生产端生成 UUID） */
    private String eventId;

    /** 日志类型（字典 log_type：OPERATION / LOGIN / EXCEPTION / SYSTEM） */
    private String logType;

    /** 日志级别（字典 log_level：INFO / WARN / ERROR） */
    private String logLevel;

    /** 所属模块（字典 log_module） */
    private String module;

    /** 操作描述 */
    private String action;

    /** 链路标识（响应头 X-Trace-Id） */
    private String traceId;

    /** 实例标识（hostname:port 或 INSTANCE_ID，多实例部署时区分日志来源） */
    private String instanceId;

    /** 操作人 id（未登录 / 登录失败为空） */
    private Long userId;

    /** 操作人登录名（登录失败时为尝试账号） */
    private String username;

    /** 客户端 IP */
    private String ip;

    /** HTTP 方法 */
    private String method;

    /** 请求路径（不含查询串） */
    private String uri;

    /** 请求参数（JSON，已脱敏并截断） */
    private String params;

    /** HTTP 状态码 */
    private Integer httpStatus;

    /** 业务响应码（0 成功） */
    private Integer resultCode;

    /** 是否成功：1 成功 / 0 失败 */
    private Integer success;

    /** 处理耗时（毫秒） */
    private Integer durationMs;

    /** 异常摘要（不含堆栈） */
    private String errorMessage;

    /** 浏览器 / 客户端标识 */
    private String userAgent;

    /** 记录时间 */
    private LocalDateTime createdAt;
}
