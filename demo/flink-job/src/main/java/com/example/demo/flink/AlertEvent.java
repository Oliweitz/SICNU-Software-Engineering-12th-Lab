package com.example.demo.flink;

/** 连续走神告警输出（写入 classroom-alerts） */
public class AlertEvent {

    public Long sessionId;

    public Integer studentNo;

    public String type;

    public Integer count;

    public String time;

    public AlertEvent() {}

    @Override
    public String toString() {
        return "AlertEvent{"
                + "sessionId="
                + sessionId
                + ", studentNo="
                + studentNo
                + ", type='"
                + type
                + '\''
                + ", count="
                + count
                + ", time='"
                + time
                + '\''
                + '}';
    }
}
