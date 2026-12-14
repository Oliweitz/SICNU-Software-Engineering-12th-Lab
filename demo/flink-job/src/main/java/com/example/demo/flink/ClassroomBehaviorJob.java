package com.example.demo.flink;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import org.apache.flink.api.common.eventtime.WatermarkStrategy;
import org.apache.flink.api.common.functions.FlatMapFunction;
import org.apache.flink.api.common.functions.MapFunction;
import org.apache.flink.api.common.serialization.SimpleStringSchema;
import org.apache.flink.api.java.functions.KeySelector;
import org.apache.flink.connector.kafka.sink.KafkaRecordSerializationSchema;
import org.apache.flink.connector.kafka.sink.KafkaSink;
import org.apache.flink.connector.kafka.source.KafkaSource;
import org.apache.flink.connector.kafka.source.enumerator.initializer.OffsetsInitializer;
import org.apache.flink.connector.base.DeliveryGuarantee;
import org.apache.flink.streaming.api.datastream.DataStream;
import org.apache.flink.streaming.api.environment.StreamExecutionEnvironment;
import org.apache.flink.streaming.api.windowing.assigners.TumblingEventTimeWindows;
import org.apache.flink.streaming.api.windowing.time.Time;
import org.apache.flink.util.Collector;

/**
 * 虚拟课堂行为实时分析 Flink 演示作业
 *
 * <p>数据流：Kafka {@code classroom-behavior} → JSON 解析 → 事件时间 Watermark（允许 3s 乱序） →
 * <ul>
 *   <li>keyBy(sessionId) + 10s 滚动窗口 → 窗口统计输出到 {@code classroom-behavior-stats} 并 print；
 *   <li>keyBy(sessionId:studentNo) + Keyed State → 连续 3 次走神告警输出到 {@code classroom-alerts} 并 print。
 * </ul>
 */
public class ClassroomBehaviorJob {

    public static void main(String[] args) throws Exception {
        String bootstrapServers =
                envOrDefault("KAFKA_BOOTSTRAP_SERVERS", "kafka:9092", args, "--bootstrap");
        String behaviorTopic =
                envOrDefault(
                        "DEMO_KAFKA_BEHAVIOR_TOPIC", "classroom-behavior", args, "--behavior-topic");
        String statsTopic =
                envOrDefault(
                        "DEMO_KAFKA_STATS_TOPIC", "classroom-behavior-stats", args, "--stats-topic");
        String alertTopic =
                envOrDefault(
                        "DEMO_KAFKA_ALERT_TOPIC", "classroom-alerts", args, "--alert-topic");
        String checkpointDir =
                envOrDefault(
                        "FLINK_CHECKPOINT_DIR",
                        "file:///opt/flink/checkpoints",
                        args,
                        "--checkpoint-dir");

        StreamExecutionEnvironment env = StreamExecutionEnvironment.getExecutionEnvironment();
        env.setParallelism(2);
        env.enableCheckpointing(10_000L);
        env.getCheckpointConfig().setMinPauseBetweenCheckpoints(5_000L);
        env.getCheckpointConfig().setCheckpointStorage(checkpointDir);

        KafkaSource<String> source =
                KafkaSource.<String>builder()
                        .setBootstrapServers(bootstrapServers)
                        .setTopics(behaviorTopic)
                        .setGroupId("flink-classroom-behavior")
                        .setStartingOffsets(OffsetsInitializer.latest())
                        .setValueOnlyDeserializer(new SimpleStringSchema())
                        .build();

        DataStream<BehaviorEvent> events =
                env.fromSource(source, WatermarkStrategy.noWatermarks(), "kafka-behavior-source")
                        .flatMap(new JsonToEventParser())
                        .returns(BehaviorEvent.class)
                        .assignTimestampsAndWatermarks(
                                WatermarkStrategy.<BehaviorEvent>forBoundedOutOfOrderness(
                                                Duration.ofSeconds(3))
                                        .withTimestampAssigner(
                                                (event, ts) ->
                                                        event.occurredAt == null
                                                                ? System.currentTimeMillis()
                                                                : event.occurredAt)
                                        .withIdleness(Duration.ofSeconds(10)))
                        .name("parse-events-watermark");

        // 1) 课堂维度 10s 窗口统计
        DataStream<SessionWindowStat> stats =
                events.keyBy(new SessionKeySelector())
                        .window(TumblingEventTimeWindows.of(Time.seconds(10)))
                        .aggregate(new BehaviorWindowAggregate(), new BehaviorWindowResult())
                        .name("session-window-stats");
        stats.map(new StatToJson()).name("stats-to-json").sinkTo(kafkaSink(statsTopic, bootstrapServers))
                .name("kafka-stats-sink");
        stats.print("WINDOW_STATS");

        // 2) 学生维度连续走神告警
        DataStream<AlertEvent> alerts =
                events.keyBy(new StudentKeySelector())
                        .process(new AlertProcessFunction())
                        .name("consecutive-distract-alerts");
        alerts.map(new AlertToJson()).name("alerts-to-json").sinkTo(kafkaSink(alertTopic, bootstrapServers))
                .name("kafka-alerts-sink");
        alerts.print("ALERTS");

        env.execute("classroom-behavior-flink-job");
    }

    private static KafkaSink<String> kafkaSink(String topic, String bootstrapServers) {
        return KafkaSink.<String>builder()
                .setBootstrapServers(bootstrapServers)
                .setRecordSerializer(
                        KafkaRecordSerializationSchema.<String>builder()
                                .setTopic(topic)
                                .setValueSerializationSchema(new SimpleStringSchema())
                                .build())
                .setDeliveryGuarantee(DeliveryGuarantee.AT_LEAST_ONCE)
                .build();
    }

    private static String envOrDefault(
            String envName, String defaultValue, String[] args, String argName) {
        for (int i = 0; i < args.length - 1; i++) {
            if (argName.equals(args[i])) {
                return args[i + 1];
            }
        }
        String env = System.getenv(envName);
        return env == null || env.isBlank() ? defaultValue : env;
    }

    /** 窗口 key：sessionId */
    public static class SessionKeySelector implements KeySelector<BehaviorEvent, Long> {
        @Override
        public Long getKey(BehaviorEvent event) {
            return event.sessionId;
        }
    }

    /** 告警 key：sessionId:studentNo */
    public static class StudentKeySelector implements KeySelector<BehaviorEvent, String> {
        @Override
        public String getKey(BehaviorEvent event) {
            return event.sessionId + ":" + event.studentNo;
        }
    }

    /** JSON → BehaviorEvent，字段不完整的消息直接丢弃 */
    public static class JsonToEventParser implements FlatMapFunction<String, BehaviorEvent> {

        private transient ObjectMapper mapper;

        @Override
        public void flatMap(String value, Collector<BehaviorEvent> out) {
            if (mapper == null) {
                mapper = new ObjectMapper();
            }
            try {
                BehaviorEvent event = mapper.readValue(value, BehaviorEvent.class);
                if (event.sessionId != null
                        && event.studentNo != null
                        && event.behavior != null) {
                    out.collect(event);
                }
            } catch (Exception ignored) {
                // 非法 JSON 直接忽略，避免影响流作业
            }
        }
    }

    public static class StatToJson implements MapFunction<SessionWindowStat, String> {
        private transient ObjectMapper mapper;

        @Override
        public String map(SessionWindowStat value) throws Exception {
            if (mapper == null) {
                mapper = new ObjectMapper();
            }
            return mapper.writeValueAsString(value);
        }
    }

    public static class AlertToJson implements MapFunction<AlertEvent, String> {
        private transient ObjectMapper mapper;

        @Override
        public String map(AlertEvent value) throws Exception {
            if (mapper == null) {
                mapper = new ObjectMapper();
            }
            return mapper.writeValueAsString(value);
        }
    }
}
