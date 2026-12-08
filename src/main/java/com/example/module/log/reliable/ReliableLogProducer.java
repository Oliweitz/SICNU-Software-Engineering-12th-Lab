package com.example.module.log.reliable;

import com.example.module.log.entity.SysLog;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/** 把日志事件同步写入 Redis Stream（返回前已完成 XADD）。 */
@Component
@RequiredArgsConstructor
public class ReliableLogProducer {

    private final StringRedisTemplate redisTemplate;

    private final LogEventCodec codec;

    private final ReliableLogProperties properties;

    public void enqueue(SysLog entry) {
        String payload = codec.encode(entry);
        redisTemplate
                .opsForStream()
                .add(
                        properties.getStreamKey(),
                        Map.of("eventId", entry.getEventId(), "payload", payload));
    }
}
