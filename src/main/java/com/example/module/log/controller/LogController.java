package com.example.module.log.controller;

import com.alibaba.excel.EasyExcel;
import com.example.common.BizException;
import com.example.common.PageResult;
import com.example.common.Result;
import com.example.common.ResultCode;
import com.example.module.log.dto.LogExportRow;
import com.example.module.log.dto.LogQuery;
import com.example.module.log.dto.LogSummaryVO;
import com.example.module.log.dto.LogVO;
import com.example.module.log.dto.SlowApiStatsVO;
import com.example.module.log.service.LogService;
import com.example.module.log.support.LogAuditRecorder;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 系统日志查询与导出接口（管理员：查询 log:read / 导出 log:export）
 *
 * <ul>
 *   <li>GET /api/v1/logs —— 分页查询（类型 / 级别 / 模块 / 关键字 / 时间范围）
 *   <li>GET /api/v1/logs/summary —— 顶部统计卡片
 *   <li>GET /api/v1/logs/export —— 按相同筛选条件导出 Excel（最多 10000 条）
 *   <li>GET /api/v1/logs/{id} —— 单条详情（完整参数与异常信息）
 * </ul>
 *
 * <p>本控制器不经过操作日志切面（避免查询日志产生日志的自我放大）， 但查询、详情、导出都会由 {@code LogAuditRecorder} 显式写一条 SYSTEM 访问审计。
 */
@RestController
@RequestMapping("/api/v1/logs")
@RequiredArgsConstructor
public class LogController {

    /** 深分页上限：OFFSET 超过该值后 MySQL 需要逐行回表，代价不可控 */
    private static final long MAX_OFFSET = 10_000L;

    private final LogService logService;

    private final LogAuditRecorder auditRecorder;

    /** 分页查询日志（查询审计日志本身也会写一条 SYSTEM 日志） */
    @GetMapping
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).LOG_READ)")
    public Result<PageResult<LogVO>> pageLogs(LogQuery query, HttpServletRequest request) {
        validatePage(query.getPageNum(), query.getPageSize());
        PageResult<LogVO> result = logService.pageLogs(query);
        auditRecorder.record(request, "查询系统日志", query, true);
        return Result.ok(result);
    }

    /** 顶部统计 */
    @GetMapping("/summary")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).LOG_READ)")
    public Result<LogSummaryVO> summary() {
        return Result.ok(logService.summary());
    }

    /** 慢接口统计：P50/P95/P99 与最慢接口 TopN（默认近 24 小时前 10 个） */
    @GetMapping("/slow-stats")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).LOG_READ)")
    public Result<SlowApiStatsVO> slowStats(
            @RequestParam(defaultValue = "24") int hours,
            @RequestParam(defaultValue = "10") int top) {
        return Result.ok(logService.slowStats(hours, top));
    }

    /** 按当前筛选条件导出 Excel（批量外带，单独授权 log:export，并写访问审计） */
    @GetMapping("/export")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).LOG_EXPORT)")
    public void export(LogQuery query, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        List<LogExportRow> rows = logService.exportRows(query);
        String filename =
                URLEncoder.encode("系统日志_" + LocalDate.now() + ".xlsx", StandardCharsets.UTF_8)
                        .replace("+", "%20");
        response.setContentType(
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setHeader("Content-Disposition", "attachment; filename*=UTF-8''" + filename);
        try {
            EasyExcel.write(response.getOutputStream(), LogExportRow.class)
                    .sheet("系统日志")
                    .doWrite(rows);
            auditRecorder.record(
                    request, "导出系统日志", Map.of("rows", rows.size(), "query", query), true);
        } catch (IOException e) {
            auditRecorder.record(request, "导出系统日志", Map.of("query", query), false);
            throw e;
        }
    }

    /** 日志详情（查看完整参数与异常摘要同样记访问审计） */
    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).LOG_READ)")
    public Result<LogVO> getDetail(@PathVariable Long id, HttpServletRequest request) {
        LogVO logDetail = logService.getDetail(id);
        auditRecorder.record(request, "查看日志详情", Map.of("id", id), true);
        return Result.ok(logDetail);
    }

    private void validatePage(long pageNum, long pageSize) {
        if (pageNum < 1 || pageSize < 1 || pageSize > 100) {
            throw new BizException(ResultCode.BAD_REQUEST, "分页参数不合法：pageNum≥1，1≤pageSize≤100");
        }
        // 除法比较，避免 pageNum 过大时乘法溢出
        if (pageNum - 1 > MAX_OFFSET / pageSize) {
            throw new BizException(
                    ResultCode.BAD_REQUEST, "分页过深：最多翻到第 " + MAX_OFFSET + " 条记录之前，请缩小时间范围后重试");
        }
    }
}
