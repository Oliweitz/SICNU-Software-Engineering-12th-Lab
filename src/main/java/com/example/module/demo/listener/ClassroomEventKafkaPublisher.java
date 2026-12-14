package com.example.module.demo.listener;

import com.example.module.classroom.dto.ClassroomEventVO;
import com.example.module.classroom.event.ClassroomEventRecordedEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicLong;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

/**
 * 把虚拟课堂行为事件桥接到 Kafka（仅 demo-kafka profile）
 *
 * <p>监听课堂模块发布的 {@link ClassroomEventRecordedEvent}，在独立线程中发送到 {@code
 * classroom-behavior}（key=sessionId）。发送失败只记录日志/计数，绝不影响课堂流程。
 */
@Slf4j
@Component
@Profile("demo-kafka")
public class ClassroomEventKafkaPublisher {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private final KafkaTemplate<String, String> kafkaTemplate;

    private final ObjectMapper objectMapper;

    private final String behaviorTopic;

    private final ExecutorService executor =
            Executors.newSingleThreadExecutor(
                    runnable -> {
                        Thread thread = new Thread(runnable, "demo-kafka-publisher");
                        thread.setDaemon(true);
                        return thread;
                    });

    private final AtomicLong sentCount = new AtomicLong();

    private final AtomicLong failedCount = new AtomicLong();

    public ClassroomEventKafkaPublisher(
            KafkaTemplate<String, String> kafkaTemplate,
            ObjectMapper objectMapper,
            @Value("${demo.kafka.behavior-topic:classroom-behavior}") String behaviorTopic) {
        this.kafkaTemplate = kafkaTemplate;
        this.objectMapper = objectMapper;
        this.behaviorTopic = behaviorTopic;
    }

    @EventListener
    public void onClassroomEventRecorded(ClassroomEventRecordedEvent event) {
        if (event == null || event.event() == null) {
            return;
        }
        publishEvent(event.event());
    }

    /** 将课堂行为事件异步发送到 Kafka（供事件监听与演示模拟接口共用） */
    public void publishEvent(ClassroomEventVO event) {
        long occurredAt =
                event.getOccurredAt() == null
                        ? System.currentTimeMillis()
                        : event.getOccurredAt().atZone(ZONE).toInstant().toEpochMilli();
        send(
                event.getSessionId(),
                event.getStudentNo(),
                event.getBehavior(),
                event.getId() == null ? null : String.valueOf(event.getId()),
                occurredAt,
                event.getPayload());
    }

    /** 现场演示用：直接向 Kafka 注入 N 条走神事件（不写库），用于触发 Flink 连续走神告警 */
    public void sendSimulatedDistract(long sessionId, int studentNo, int count) {
        long base = System.currentTimeMillis();
        for (int i = 0; i < count; i++) {
            send(sessionId, studentNo, "DISTRACT", UUID.randomUUID().toString(), base + i, null);
        }
    }

    public long getSentCount() {
        return sentCount.get();
    }

    public long getFailedCount() {
        return failedCount.get();
    }

    private void send(
            Long sessionId,
            Integer studentNo,
            String behavior,
            String eventId,
            long occurredAt,
            Object payload) {
        if (sessionId == null || studentNo == null || behavior == null) {
            return;
        }
        try {
            executor.execute(
                    () -> doSend(sessionId, studentNo, behavior, eventId, occurredAt, payload));
        } catch (RejectedExecutionException e) {
            failedCount.incrementAndGet();
            log.debug("demo-kafka 发布器已关闭，忽略事件: sessionId={}", sessionId);
        }
    }

    private void doSend(
            Long sessionId,
            Integer studentNo,
            String behavior,
            String eventId,
            long occurredAt,
            Object payload) {
        try {
            Map<String, Object> message = new LinkedHashMap<>();
            message.put("eventId", eventId);
            message.put("sessionId", sessionId);
            message.put("studentNo", studentNo);
            message.put("behavior", behavior);
            message.put("occurredAt", occurredAt);
            message.put("payload", payload);
            String json = objectMapper.writeValueAsString(message);
            kafkaTemplate
                    .send(behaviorTopic, String.valueOf(sessionId), json)
                    .whenComplete(
                            (result, error) -> {
                                if (error != null) {
                                    failedCount.incrementAndGet();
                                    log.warn(
                                            "demo-kafka 发送失败: topic={}, sessionId={}, error={}",
                                            behaviorTopic,
                                            sessionId,
                                            error.getMessage());
                                } else {
                                    sentCount.incrementAndGet();
                                }
                            });
        } catch (Exception e) {
            failedCount.incrementAndGet();
            log.warn("demo-kafka 发送异常: sessionId={}, error={}", sessionId, e.getMessage());
        }
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }
}
