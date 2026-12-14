package com.example.module.demo.listener;

import com.example.module.demo.dto.RealtimeAlert;
import com.example.module.demo.dto.RealtimeSessionStat;
import com.example.module.demo.service.DemoRealtimeStore;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** 消费 Flink 输出的窗口统计与告警，写入演示缓存（仅 demo-kafka profile） */
@Slf4j
@Component
@Profile("demo-kafka")
@RequiredArgsConstructor
public class DemoRealtimeKafkaListener {

    private final ObjectMapper objectMapper;

    private final DemoRealtimeStore store;

    @KafkaListener(
            id = "demoStatsListener",
            topics = "${demo.kafka.stats-topic:classroom-behavior-stats}",
            groupId = "${demo.kafka.consumer-group:ai-trial-demo-web}")
    public void onStats(String message) {
        try {
            store.upsertStat(objectMapper.readValue(message, RealtimeSessionStat.class));
        } catch (Exception e) {
            log.warn("demo-kafka 解析统计消息失败: {}", e.getMessage());
        }
    }

    @KafkaListener(
            id = "demoAlertListener",
            topics = "${demo.kafka.alert-topic:classroom-alerts}",
            groupId = "${demo.kafka.consumer-group:ai-trial-demo-web}")
    public void onAlert(String message) {
        try {
            store.addAlert(objectMapper.readValue(message, RealtimeAlert.class));
        } catch (Exception e) {
            log.warn("demo-kafka 解析告警消息失败: {}", e.getMessage());
        }
    }
}
