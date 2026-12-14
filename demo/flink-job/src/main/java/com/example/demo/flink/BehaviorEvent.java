package com.example.demo.flink;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** Kafka classroom-behavior 事件（与项目 ClassroomEventVO / student_behavior_event 字段对齐） */
@JsonIgnoreProperties(ignoreUnknown = true)
public class BehaviorEvent {

    public String eventId;

    public Long sessionId;

    public Integer studentNo;

    public String behavior;

    /** 事件时间：Asia/Shanghai 时区的毫秒时间戳 */
    public Long occurredAt;

    public BehaviorEvent() {}
}
