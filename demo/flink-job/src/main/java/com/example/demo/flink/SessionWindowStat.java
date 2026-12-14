package com.example.demo.flink;

/** Flink 10s 窗口统计输出（写入 classroom-behavior-stats，并展示在演示页） */
public class SessionWindowStat {

    public Long sessionId;

    public String windowStart;

    public String windowEnd;

    public Long eventCount;

    public Double focusRate;

    public Long interactionCount;

    public Long distractCount;

    public SessionWindowStat() {}

    @Override
    public String toString() {
        return "SessionWindowStat{"
                + "sessionId="
                + sessionId
                + ", window=["
                + windowStart
                + " ~ "
                + windowEnd
                + "], eventCount="
                + eventCount
                + ", focusRate="
                + focusRate
                + "%, interactionCount="
                + interactionCount
                + ", distractCount="
                + distractCount
                + '}';
    }
}
