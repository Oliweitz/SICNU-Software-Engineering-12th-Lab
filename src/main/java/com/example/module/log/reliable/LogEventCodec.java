package com.example.module.log.reliable;

import com.example.module.log.entity.SysLog;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 日志事件在 Redis Stream 中的 JSON 编解码。 */
@Component
@RequiredArgsConstructor
public class LogEventCodec {

    private final ObjectMapper objectMapper;

    public String encode(SysLog entry) {
        try {
            return objectMapper.writeValueAsString(entry);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("系统日志序列化失败", e);
        }
    }

    public SysLog decode(String payload) {
        try {
            return objectMapper.readValue(payload, SysLog.class);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("系统日志反序列化失败", e);
        }
    }
}
