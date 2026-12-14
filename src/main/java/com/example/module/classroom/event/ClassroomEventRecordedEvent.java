package com.example.module.classroom.event;

import com.example.module.classroom.dto.ClassroomEventVO;

/**
 * 虚拟课堂行为事件已持久化事件
 *
 * <p>课堂模块只发布该 Spring 事件，不直接依赖 Kafka；{@code demo-kafka} profile 下的发布器监听后 将事件写入 Kafka 演示管道，默认 profile
 * 下无任何监听者，行为与原来一致。
 */
public record ClassroomEventRecordedEvent(ClassroomEventVO event) {}
