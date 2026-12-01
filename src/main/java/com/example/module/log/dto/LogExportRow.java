package com.example.module.log.dto;

import com.alibaba.excel.annotation.ExcelProperty;
import com.alibaba.excel.annotation.write.style.ColumnWidth;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 系统日志 Excel 导出行
 *
 * <p>列顺序与日志中心表格一致：时间、级别、类型、模块、操作、操作人、IP、请求、 参数（已脱敏）、状态、结果、耗时、异常、TraceId、User-Agent。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LogExportRow {

    @ExcelProperty("时间")
    @ColumnWidth(20)
    private String createdAt;

    @ExcelProperty("级别")
    @ColumnWidth(8)
    private String level;

    @ExcelProperty("类型")
    @ColumnWidth(10)
    private String type;

    @ExcelProperty("模块")
    @ColumnWidth(12)
    private String module;

    @ExcelProperty("操作")
    @ColumnWidth(28)
    private String action;

    @ExcelProperty("操作人")
    @ColumnWidth(14)
    private String username;

    @ExcelProperty("IP")
    @ColumnWidth(16)
    private String ip;

    @ExcelProperty("请求方法")
    @ColumnWidth(10)
    private String method;

    @ExcelProperty("请求路径")
    @ColumnWidth(32)
    private String uri;

    @ExcelProperty("请求参数（脱敏）")
    @ColumnWidth(60)
    private String params;

    @ExcelProperty("HTTP 状态")
    @ColumnWidth(10)
    private Integer httpStatus;

    @ExcelProperty("业务码")
    @ColumnWidth(9)
    private Integer resultCode;

    @ExcelProperty("结果")
    @ColumnWidth(8)
    private String success;

    @ExcelProperty("耗时(ms)")
    @ColumnWidth(10)
    private Integer durationMs;

    @ExcelProperty("异常摘要")
    @ColumnWidth(50)
    private String errorMessage;

    @ExcelProperty("TraceId")
    @ColumnWidth(36)
    private String traceId;

    @ExcelProperty("实例")
    @ColumnWidth(24)
    private String instanceId;

    @ExcelProperty("User-Agent")
    @ColumnWidth(50)
    private String userAgent;
}
