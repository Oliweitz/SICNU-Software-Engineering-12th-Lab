package com.example.module.log.reliable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.example.module.log.entity.SysLog;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.time.LocalDateTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Redis Stream 日志事件编解码：字段与时间必须无损往返。 */
class LogEventCodecTest {

    private final LogEventCodec codec =
            new LogEventCodec(new ObjectMapper().registerModule(new JavaTimeModule()));

    @Test
    @DisplayName("SysLog 编码后可完整解码，eventId 与 createdAt 保持重试幂等语义")
    void roundTripKeepsIdempotencyFields() {
        SysLog entry = new SysLog();
        entry.setEventId("evt-123");
        entry.setLogType("OPERATION");
        entry.setLogLevel("INFO");
        entry.setModule("log");
        entry.setAction("导出系统日志");
        entry.setUsername("admin");
        entry.setHttpStatus(200);
        entry.setResultCode(0);
        entry.setSuccess(1);
        entry.setCreatedAt(LocalDateTime.of(2026, 12, 8, 10, 30, 0));
        entry.setInstanceId("host:8080");

        String json = codec.encode(entry);
        SysLog decoded = codec.decode(json);

        assertNotNull(decoded);
        assertEquals("evt-123", decoded.getEventId());
        assertEquals(entry.getCreatedAt(), decoded.getCreatedAt());
        assertEquals("OPERATION", decoded.getLogType());
        assertEquals("导出系统日志", decoded.getAction());
        assertEquals(200, decoded.getHttpStatus());
        assertEquals("host:8080", decoded.getInstanceId());
    }
}
