package com.example.demo.flink;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import org.apache.flink.streaming.api.functions.windowing.ProcessWindowFunction;
import org.apache.flink.streaming.api.windowing.windows.TimeWindow;
import org.apache.flink.util.Collector;

/** 把窗口聚合结果封装为带窗口起止时间与专注率的输出对象 */
public class BehaviorWindowResult
        extends ProcessWindowFunction<BehaviorAccumulator, SessionWindowStat, Long, TimeWindow> {

    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
                    .withZone(ZoneId.of("Asia/Shanghai"));

    @Override
    public void process(
            Long sessionId,
            Context context,
            Iterable<BehaviorAccumulator> elements,
            Collector<SessionWindowStat> out) {
        BehaviorAccumulator acc = elements.iterator().next();
        SessionWindowStat stat = new SessionWindowStat();
        stat.sessionId = sessionId;
        stat.windowStart = TIME_FORMAT.format(Instant.ofEpochMilli(context.window().getStart()));
        stat.windowEnd = TIME_FORMAT.format(Instant.ofEpochMilli(context.window().getEnd()));
        stat.eventCount = acc.count;
        stat.interactionCount = acc.interactionCount;
        stat.distractCount = acc.distractCount;
        stat.focusRate =
                acc.count == 0
                        ? 0.0
                        : Math.round(acc.focusCount * 1000.0 / acc.count) / 10.0;
        out.collect(stat);
    }
}
