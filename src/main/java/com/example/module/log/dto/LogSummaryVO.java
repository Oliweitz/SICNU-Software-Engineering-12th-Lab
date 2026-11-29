package com.example.module.log.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 日志中心顶部统计卡片 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LogSummaryVO {

    /** 全部日志条数 */
    private long total;

    /** 今日日志条数 */
    private long today;

    /** 近 24 小时 ERROR 条数 */
    private long error24h;

    /** 近 24 小时登录失败条数 */
    private long loginFail24h;

    /** 近 24 小时操作日志条数 */
    private long operation24h;
}
