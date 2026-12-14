package com.example.module.demo.controller;

import com.example.common.BizException;
import com.example.common.Result;
import com.example.common.ResultCode;
import com.example.module.demo.dto.RealtimeStatsVO;
import com.example.module.demo.listener.ClassroomEventKafkaPublisher;
import com.example.module.demo.service.DemoRealtimeStore;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Kafka + Flink 演示页接口（仅 demo-kafka profile 下注册）
 *
 * <ul>
 *   <li>GET /api/v1/demo/realtime-stats —— Flink 输出的各课堂最新窗口统计 + 最近告警
 *   <li>POST /api/v1/demo/simulate-distract —— 演示用：向 Kafka 注入 N 条走神事件触发告警
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/demo")
@Profile("demo-kafka")
@RequiredArgsConstructor
public class DemoRealtimeController {

    private final DemoRealtimeStore store;

    private final ClassroomEventKafkaPublisher publisher;

    @GetMapping("/realtime-stats")
    public Result<RealtimeStatsVO> realtimeStats() {
        return Result.ok(store.snapshot());
    }

    @PostMapping("/simulate-distract")
    public Result<Map<String, Object>> simulateDistract(
            @RequestParam Long sessionId,
            @RequestParam Integer studentNo,
            @RequestParam(defaultValue = "3") Integer count) {
        if (sessionId == null || sessionId <= 0 || studentNo == null || studentNo <= 0) {
            throw new BizException(ResultCode.BAD_REQUEST, "sessionId 与 studentNo 必须为正整数");
        }
        int safeCount = Math.max(1, Math.min(count == null ? 3 : count, 10));
        publisher.sendSimulatedDistract(sessionId, studentNo, safeCount);
        return Result.ok(Map.of("sessionId", sessionId, "studentNo", studentNo, "sent", safeCount));
    }
}
