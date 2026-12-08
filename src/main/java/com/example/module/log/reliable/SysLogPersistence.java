package com.example.module.log.reliable;

import com.example.module.log.entity.SysLog;
import com.example.module.log.mapper.SysLogMapper;
import com.example.module.log.support.LogInstanceIdProvider;
import com.example.module.log.support.LogSanitizer;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 系统日志落库（唯一写入口）
 *
 * <p>幂等：消息重投时 event_id + created_at 命中唯一键 uk_event，视为已写入并忽略。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SysLogPersistence {

    private final SysLogMapper logMapper;

    private final LogInstanceIdProvider instanceIdProvider;

    private final MeterRegistry meterRegistry;

    public void persist(SysLog entry) {
        if (entry == null) {
            return;
        }
        prepare(entry);
        try {
            logMapper.insert(entry);
        } catch (DuplicateKeyException e) {
            meterRegistry.counter("sys.log.duplicate").increment();
        } catch (DataIntegrityViolationException e) {
            if (isDuplicateKey(e)) {
                meterRegistry.counter("sys.log.duplicate").increment();
                return;
            }
            meterRegistry.counter("sys.log.write.failed").increment();
            log.error("系统日志落库失败: type={}, uri={}", entry.getLogType(), entry.getUri(), e);
            throw e;
        } catch (Exception e) {
            meterRegistry.counter("sys.log.write.failed").increment();
            log.error("系统日志落库失败: type={}, uri={}", entry.getLogType(), entry.getUri(), e);
            throw e;
        }
    }

    private void prepare(SysLog entry) {
        if (!StringUtils.hasText(entry.getEventId())) {
            entry.setEventId(UUID.randomUUID().toString());
        }
        if (entry.getCreatedAt() == null) {
            entry.setCreatedAt(LocalDateTime.now());
        }
        if (!StringUtils.hasText(entry.getInstanceId())) {
            entry.setInstanceId(LogSanitizer.truncate(instanceIdProvider.getInstanceId(), 100));
        }
    }

    private static boolean isDuplicateKey(DataIntegrityViolationException e) {
        Throwable cause = e.getMostSpecificCause();
        String message = cause == null ? null : cause.getMessage();
        return message != null
                && (message.contains("Duplicate entry")
                        || message.contains("uk_event")
                        || message.contains("PRIMARY"));
    }
}
