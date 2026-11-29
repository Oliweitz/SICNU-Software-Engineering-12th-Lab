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
import com.example.module.log.service.LogService;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 系统日志查询与导出接口（管理员，权限码 log:read）
 *
 * <ul>
 *   <li>GET /api/v1/logs —— 分页查询（类型 / 级别 / 模块 / 关键字 / 时间范围）
 *   <li>GET /api/v1/logs/summary —— 顶部统计卡片
 *   <li>GET /api/v1/logs/export —— 按相同筛选条件导出 Excel（最多 10000 条）
 *   <li>GET /api/v1/logs/{id} —— 单条详情（完整参数与异常信息）
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/logs")
@RequiredArgsConstructor
public class LogController {

    private final LogService logService;

    /** 分页查询日志 */
    @GetMapping
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).LOG_READ)")
    public Result<PageResult<LogVO>> page(LogQuery query) {
        validatePage(query.getPageNum(), query.getPageSize());
        return Result.ok(logService.page(query));
    }

    /** 顶部统计 */
    @GetMapping("/summary")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).LOG_READ)")
    public Result<LogSummaryVO> summary() {
        return Result.ok(logService.summary());
    }

    /** 按当前筛选条件导出 Excel */
    @GetMapping("/export")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).LOG_READ)")
    public void export(LogQuery query, HttpServletResponse response) throws IOException {
        List<LogExportRow> rows = logService.exportRows(query);
        String filename =
                URLEncoder.encode("系统日志_" + LocalDate.now() + ".xlsx", StandardCharsets.UTF_8)
                        .replace("+", "%20");
        response.setContentType(
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setHeader("Content-Disposition", "attachment; filename*=UTF-8''" + filename);
        EasyExcel.write(response.getOutputStream(), LogExportRow.class).sheet("系统日志").doWrite(rows);
    }

    /** 日志详情 */
    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).LOG_READ)")
    public Result<LogVO> detail(@PathVariable Long id) {
        return Result.ok(logService.detail(id));
    }

    private void validatePage(long pageNum, long pageSize) {
        if (pageNum < 1 || pageSize < 1 || pageSize > 100) {
            throw new BizException(ResultCode.BAD_REQUEST, "分页参数不合法：pageNum≥1，1≤pageSize≤100");
        }
    }
}
