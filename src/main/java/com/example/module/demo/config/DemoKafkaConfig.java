package com.example.module.demo.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.config.TopicBuilder;

/**
 * 演示 profile 的 Kafka 配置（仅在 demo-kafka profile 下生效）
 *
 * <p>定义 3 个 topic：behavior 3 分区（key=sessionId 保序/并行）、stats 3 分区、alerts 1 分区。 即使 Kafka 未启动，{@code
 * fail-fast=false} 也只记录警告，不影响应用启动。
 */
@Configuration
@Profile("demo-kafka")
@EnableKafka
public class DemoKafkaConfig {

    @Bean
    public NewTopic classroomBehaviorTopic(
            @Value("${demo.kafka.behavior-topic:classroom-behavior}") String name) {
        return TopicBuilder.name(name).partitions(3).replicas(1).build();
    }

    @Bean
    public NewTopic classroomStatsTopic(
            @Value("${demo.kafka.stats-topic:classroom-behavior-stats}") String name) {
        return TopicBuilder.name(name).partitions(3).replicas(1).build();
    }

    @Bean
    public NewTopic classroomAlertTopic(
            @Value("${demo.kafka.alert-topic:classroom-alerts}") String name) {
        return TopicBuilder.name(name).partitions(1).replicas(1).build();
    }
}
