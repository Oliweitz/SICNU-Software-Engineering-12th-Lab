package com.example.demo.flink;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import org.apache.flink.api.common.state.ValueState;
import org.apache.flink.api.common.state.ValueStateDescriptor;
import org.apache.flink.api.common.typeinfo.Types;
import org.apache.flink.configuration.Configuration;
import org.apache.flink.streaming.api.functions.KeyedProcessFunction;
import org.apache.flink.util.Collector;

/**
 * 连续走神状态检测：按 sessionId:studentNo 维护 ValueState 计数，连续 3 次 DISTRACT 触发告警
 *
 * <p>其他行为会把计数清零；告警后计数归零避免持续刷屏。用于演示 Flink 的 Keyed State。
 */
public class AlertProcessFunction extends KeyedProcessFunction<String, BehaviorEvent, AlertEvent> {

    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
                    .withZone(ZoneId.of("Asia/Shanghai"));

    private transient ValueState<Integer> consecutiveDistract;

    @Override
    public void open(Configuration parameters) {
        consecutiveDistract =
                getRuntimeContext()
                        .getState(new ValueStateDescriptor<>("consecutive-distract", Types.INT));
    }

    @Override
    public void processElement(
            BehaviorEvent event, Context ctx, Collector<AlertEvent> out) throws Exception {
        if (event == null || event.behavior == null) {
            return;
        }
        if (!"DISTRACT".equals(event.behavior)) {
            consecutiveDistract.update(0);
            return;
        }
        Integer previous = consecutiveDistract.value();
        int count = (previous == null ? 0 : previous) + 1;
        if (count >= 3) {
            long occurredAt =
                    event.occurredAt == null ? System.currentTimeMillis() : event.occurredAt;
            AlertEvent alert = new AlertEvent();
            alert.sessionId = event.sessionId;
            alert.studentNo = event.studentNo;
            alert.type = "CONSECUTIVE_DISTRACT";
            alert.count = count;
            alert.time = TIME_FORMAT.format(Instant.ofEpochMilli(occurredAt));
            out.collect(alert);
            consecutiveDistract.update(0);
        } else {
            consecutiveDistract.update(count);
        }
    }
}
