package com.example.module.demo.service;

import com.example.module.demo.dto.RealtimeAlert;
import com.example.module.demo.dto.RealtimeSessionStat;
import com.example.module.demo.dto.RealtimeStatsVO;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * 演示页实时学情缓存（仅 demo-kafka profile）
 *
 * <p>由 {@code @KafkaListener} 写入 Flink 输出的窗口统计与告警，供前端轮询接口读取； 仅保留最新窗口与最近 50 条告警，演示够用。
 */
@Component
@Profile("demo-kafka")
public class DemoRealtimeStore {

    private static final DateTimeFormatter DATE_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final int MAX_ALERTS = 50;

    private final Map<Long, RealtimeSessionStat> stats = new ConcurrentHashMap<>();

    private final Deque<RealtimeAlert> alerts = new ConcurrentLinkedDeque<>();

    private volatile String updatedAt;

    public void upsertStat(RealtimeSessionStat stat) {
        if (stat == null || stat.getSessionId() == null) {
            return;
        }
        stats.put(stat.getSessionId(), stat);
        updatedAt = LocalDateTime.now().format(DATE_TIME);
    }

    public void addAlert(RealtimeAlert alert) {
        if (alert == null) {
            return;
        }
        alerts.addFirst(alert);
        while (alerts.size() > MAX_ALERTS) {
            alerts.pollLast();
        }
        updatedAt = LocalDateTime.now().format(DATE_TIME);
    }

    public RealtimeStatsVO snapshot() {
        List<RealtimeSessionStat> sessions =
                stats.values().stream()
                        .sorted(Comparator.comparing(RealtimeSessionStat::getSessionId))
                        .toList();
        return RealtimeStatsVO.builder()
                .sessions(sessions)
                .alerts(new ArrayList<>(alerts))
                .updatedAt(updatedAt)
                .build();
    }
}
