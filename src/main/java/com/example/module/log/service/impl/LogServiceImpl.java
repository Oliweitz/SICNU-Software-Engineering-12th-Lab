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
import com.example.module.log.entity.SysLog;
import com.example.module.log.mapper.SysLogMapper;
import com.example.module.log.service.LogService;
import com.example.module.log.support.LogInstanceIdProvider;
import com.example.module.log.support.LogSanitizer;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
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

    private final LogInstanceIdProvider instanceIdProvider;

    private final MeterRegistry meterRegistry;

    @Async("logExecutor")
    @Override
    public void record(SysLog entry) {
        if (entry == null) {
            return;
        }
        try {
            if (entry.getCreatedAt() == null) {
                entry.setCreatedAt(LocalDateTime.now());
            }
            if (!StringUtils.hasText(entry.getInstanceId())) {
                // 多实例部署时每条日志都带来源节点，便于区分日志散布在哪台机器上
                entry.setInstanceId(LogSanitizer.truncate(instanceIdProvider.getInstanceId(), 100));
            }
            logMapper.insert(entry);
        } catch (Exception e) {
            // 日志落库失败不能影响业务请求，也不能再次进入日志切面造成递归
            meterRegistry.counter("sys.log.write.failed").increment();
            log.error("系统日志落库失败: type={}, uri={}", entry.getLogType(), entry.getUri(), e);
        }
    }

    @Override
    public PageResult<LogVO> page(LogQuery query) {
        Page<SysLog> page =
                logMapper.selectPage(
                        new Page<>(query.getPageNum(), query.getPageSize()), buildWrapper(query));
        return new PageResult<>(
                page.getTotal(), page.getRecords().stream().map(this::toVO).toList());
    }

    @Override
    public LogVO detail(Long id) {
        SysLog entry = id == null ? null : logMapper.selectById(id);
        if (entry == null) {
            throw new BizException(ResultCode.NOT_FOUND, "日志不存在：" + id);
        }
        return toVO(entry);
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
                .action(LogSanitizer.truncate(entry.getAction(), 100))
                .username(LogSanitizer.truncate(entry.getUsername(), 50))
                .ip(LogSanitizer.truncate(entry.getIp(), 64))
                .method(entry.getMethod())
                .uri(LogSanitizer.truncate(entry.getUri(), 255))
                .params(LogSanitizer.truncate(entry.getParams(), 5000))
                .httpStatus(entry.getHttpStatus())
                .resultCode(entry.getResultCode())
                .success(entry.getSuccess() != null && entry.getSuccess() == 1 ? "成功" : "失败")
                .durationMs(entry.getDurationMs())
                .errorMessage(LogSanitizer.truncate(entry.getErrorMessage(), 1000))
                .traceId(entry.getTraceId())
                .instanceId(LogSanitizer.truncate(entry.getInstanceId(), 100))
                .userAgent(LogSanitizer.truncate(entry.getUserAgent(), 500))
                .build();
    }

    private String label(Map<String, String> labels, String code) {
        return code == null ? null : labels.getOrDefault(code, code);
    }

    private LogVO toVO(SysLog entry) {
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
