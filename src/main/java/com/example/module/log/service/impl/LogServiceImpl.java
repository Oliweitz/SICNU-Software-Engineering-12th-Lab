package com.example.module.log.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.common.BizException;
import com.example.common.PageResult;
import com.example.common.ResultCode;
import com.example.module.dict.dto.DictItemVO;
import com.example.module.dict.service.DictService;
import com.example.module.log.dto.LogExportRow;
import com.example.module.log.dto.LogQuery;
import com.example.module.log.dto.LogSummaryVO;
import com.example.module.log.dto.LogVO;
import com.example.module.log.dto.SlowApiStatsVO;
import com.example.module.log.entity.SysLog;
import com.example.module.log.mapper.SysLogMapper;
import com.example.module.log.reliable.ReliableLogPipeline;
import com.example.module.log.service.LogService;
import com.example.module.log.support.LogSanitizer;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/** 系统日志读写实现 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LogServiceImpl implements LogService {

    private static final DateTimeFormatter DATE_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** 单次导出上限，防止误操作导出全表 */
    private static final int EXPORT_LIMIT = 10000;

    private final SysLogMapper logMapper;

    private final DictService dictService;

    private final ReliableLogPipeline reliableLogPipeline;

    @Override
    public void record(SysLog entry) {
        if (entry == null) {
            return;
        }
        try {
            // Redis Streams 入队（失败自动回退直写 DB）；任何异常都不能影响业务请求
            reliableLogPipeline.record(entry);
        } catch (Exception e) {
            log.error("系统日志写入失败（最后兜底）: type={}, uri={}", entry.getLogType(), entry.getUri(), e);
        }
    }

    @Override
    public PageResult<LogVO> pageLogs(LogQuery query) {
        Page<SysLog> page =
                logMapper.selectPage(
                        new Page<>(query.getPageNum(), query.getPageSize()), buildWrapper(query));
        return new PageResult<>(
                page.getTotal(), page.getRecords().stream().map(this::toVo).toList());
    }

    @Override
    public LogVO getDetail(Long id) {
        SysLog entry = id == null ? null : logMapper.selectById(id);
        if (entry == null) {
            throw new BizException(ResultCode.NOT_FOUND, "日志不存在：" + id);
        }
        return toVo(entry);
    }

    @Override
    public LogSummaryVO summary() {
        LocalDateTime todayStart = LocalDate.now().atStartOfDay();
        LocalDateTime last24h = LocalDateTime.now().minusHours(24);
        return LogSummaryVO.builder()
                .total(logMapper.selectCount(null))
                .today(
                        logMapper.selectCount(
                                Wrappers.<SysLog>lambdaQuery()
                                        .ge(SysLog::getCreatedAt, todayStart)))
                .error24h(
                        logMapper.selectCount(
                                Wrappers.<SysLog>lambdaQuery()
                                        .eq(SysLog::getLogLevel, "ERROR")
                                        .ge(SysLog::getCreatedAt, last24h)))
                .loginFail24h(
                        logMapper.selectCount(
                                Wrappers.<SysLog>lambdaQuery()
                                        .eq(SysLog::getLogType, "LOGIN")
                                        .eq(SysLog::getSuccess, 0)
                                        .ge(SysLog::getCreatedAt, last24h)))
                .operation24h(
                        logMapper.selectCount(
                                Wrappers.<SysLog>lambdaQuery()
                                        .eq(SysLog::getLogType, "OPERATION")
                                        .ge(SysLog::getCreatedAt, last24h)))
                .build();
    }

    @Override
    public SlowApiStatsVO slowStats(int hours, int top) {
        int safeHours = Math.max(1, Math.min(hours, 168));
        int safeTop = Math.max(1, Math.min(top, 50));
        LocalDateTime from = LocalDateTime.now().minusHours(safeHours);
        SlowApiStatsVO stats = logMapper.selectDurationStats(from);
        if (stats == null) {
            stats = SlowApiStatsVO.builder().totalRequests(0L).build();
        }
        stats.setHours(safeHours);
        stats.setEndpoints(logMapper.selectSlowEndpoints(from, safeTop));
        return stats;
    }

    @Override
    public List<LogExportRow> exportRows(LogQuery query) {
        List<SysLog> entries =
                logMapper.selectList(buildWrapper(query).last("LIMIT " + EXPORT_LIMIT));
        Map<String, String> typeLabels = safeLabels("log_type");
        Map<String, String> levelLabels = safeLabels("log_level");
        Map<String, String> moduleLabels = safeLabels("log_module");
        return entries.stream()
                .map(entry -> toExportRow(entry, typeLabels, levelLabels, moduleLabels))
                .toList();
    }

    private LambdaQueryWrapper<SysLog> buildWrapper(LogQuery query) {
        LambdaQueryWrapper<SysLog> wrapper = Wrappers.lambdaQuery();
        if (StringUtils.hasText(query.getLogType())) {
            wrapper.eq(SysLog::getLogType, query.getLogType());
        }
        if (StringUtils.hasText(query.getLogLevel())) {
            wrapper.eq(SysLog::getLogLevel, query.getLogLevel());
        }
        if (StringUtils.hasText(query.getModule())) {
            wrapper.eq(SysLog::getModule, query.getModule());
        }
        if (StringUtils.hasText(query.getUsername())) {
            wrapper.like(SysLog::getUsername, query.getUsername());
        }
        if (StringUtils.hasText(query.getInstanceId())) {
            wrapper.eq(SysLog::getInstanceId, query.getInstanceId().trim());
        }
        if (query.getSuccess() != null) {
            wrapper.eq(SysLog::getSuccess, Boolean.TRUE.equals(query.getSuccess()) ? 1 : 0);
        }
        if (query.getStartTime() != null) {
            wrapper.ge(SysLog::getCreatedAt, query.getStartTime());
        }
        if (query.getEndTime() != null) {
            wrapper.le(SysLog::getCreatedAt, query.getEndTime());
        }
        if (StringUtils.hasText(query.getKeyword())) {
            String keyword = query.getKeyword().trim();
            wrapper.and(
                    w ->
                            w.like(SysLog::getUsername, keyword)
                                    .or()
                                    .like(SysLog::getAction, keyword)
                                    .or()
                                    .like(SysLog::getUri, keyword));
        }
        wrapper.orderByDesc(SysLog::getCreatedAt).orderByDesc(SysLog::getId);
        return wrapper;
    }

    private Map<String, String> safeLabels(String dictType) {
        try {
            return dictService.listItems(dictType).stream()
                    .collect(
                            Collectors.toMap(
                                    DictItemVO::getValue,
                                    DictItemVO::getLabel,
                                    (left, right) -> left));
        } catch (Exception e) {
            log.warn("导出日志时加载字典 {} 失败，将回退显示编码", dictType, e);
            return Map.of();
        }
    }

    private LogExportRow toExportRow(
            SysLog entry,
            Map<String, String> typeLabels,
            Map<String, String> levelLabels,
            Map<String, String> moduleLabels) {
        return LogExportRow.builder()
                .createdAt(
                        entry.getCreatedAt() == null
                                ? null
                                : entry.getCreatedAt().format(DATE_TIME))
                .level(label(levelLabels, entry.getLogLevel()))
                .type(label(typeLabels, entry.getLogType()))
                .module(label(moduleLabels, entry.getModule()))
                .action(cell(entry.getAction(), 100))
                .username(cell(entry.getUsername(), 50))
                .ip(cell(entry.getIp(), 64))
                .method(cell(entry.getMethod(), 16))
                .uri(cell(entry.getUri(), 255))
                .params(cell(entry.getParams(), 5000))
                .httpStatus(entry.getHttpStatus())
                .resultCode(entry.getResultCode())
                .success(entry.getSuccess() != null && entry.getSuccess() == 1 ? "成功" : "失败")
                .durationMs(entry.getDurationMs())
                .errorMessage(cell(entry.getErrorMessage(), 1000))
                .traceId(cell(entry.getTraceId(), 64))
                .instanceId(cell(entry.getInstanceId(), 100))
                .userAgent(cell(entry.getUserAgent(), 500))
                .build();
    }

    /** 导出单元格统一处理：先截断，再做 Excel 公式注入转义（安全报告 3.12.5） */
    private static String cell(String value, int maxLength) {
        return LogSanitizer.escapeFormula(LogSanitizer.truncate(value, maxLength));
    }

    private String label(Map<String, String> labels, String code) {
        return code == null ? null : labels.getOrDefault(code, code);
    }

    private LogVO toVo(SysLog entry) {
        return LogVO.builder()
                .id(entry.getId())
                .logType(entry.getLogType())
                .logLevel(entry.getLogLevel())
                .module(entry.getModule())
                .action(entry.getAction())
                .traceId(entry.getTraceId())
                .userId(entry.getUserId())
                .username(entry.getUsername())
                .ip(entry.getIp())
                .method(entry.getMethod())
                .uri(entry.getUri())
                .params(entry.getParams())
                .httpStatus(entry.getHttpStatus())
                .resultCode(entry.getResultCode())
                .success(entry.getSuccess() != null && entry.getSuccess() == 1)
                .durationMs(entry.getDurationMs())
                .errorMessage(entry.getErrorMessage())
                .userAgent(entry.getUserAgent())
                .instanceId(entry.getInstanceId())
                .createdAt(entry.getCreatedAt())
                .build();
    }
}
