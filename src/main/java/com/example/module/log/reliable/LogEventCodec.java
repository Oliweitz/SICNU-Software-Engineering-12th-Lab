package com.example.module.log.reliable;

import com.example.module.log.entity.SysLog;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/** 日志事件在 Redis Stream 中的 JSON 编解码。 */
@Component
@RequiredArgsConstructor
public class LogEventCodec {

    private final ObjectMapper objectMapper;

    public String encode(SysLog entry) {
        try {
            return objectMapper.writeValueAsString(entry);
        } catch (JacksonException e) {
            throw new IllegalStateException("系统日志序列化失败", e);
        }
    }

    public SysLog decode(String payload) {
        try {
            return objectMapper.readValue(payload, SysLog.class);
        } catch (JacksonException e) {
            throw new IllegalArgumentException("系统日志反序列化失败", e);
        }
    }
}
