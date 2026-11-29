package com.example.config;

import com.fasterxml.jackson.datatype.jsr310.deser.LocalDateDeserializer;
import com.fasterxml.jackson.datatype.jsr310.deser.LocalDateTimeDeserializer;
import com.fasterxml.jackson.datatype.jsr310.deser.LocalTimeDeserializer;
import com.fasterxml.jackson.datatype.jsr310.ser.LocalDateSerializer;
import com.fasterxml.jackson.datatype.jsr310.ser.LocalDateTimeSerializer;
import com.fasterxml.jackson.datatype.jsr310.ser.LocalTimeSerializer;
import java.time.format.DateTimeFormatter;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Jackson 时间格式配置
 *
 * <p>{@code spring.jackson.date-format} 只作用于 {@link java.util.Date}，对 JSR-310 的 {@link
 * java.time.LocalDateTime} 不生效。这里统一为 {@code yyyy-MM-dd HH:mm:ss}， 与数据库 DATETIME、前端 Element Plus 的
 * value-format、日志中心的展示口径保持一致。
 */
@Configuration
public class JacksonConfig {

    private static final DateTimeFormatter DATE_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    @Bean
    public Jackson2ObjectMapperBuilderCustomizer jsr310DateTimeCustomizer() {
        return builder ->
                builder.serializers(
                                new LocalDateTimeSerializer(DATE_TIME),
                                new LocalDateSerializer(DATE),
                                new LocalTimeSerializer(TIME))
                        .deserializers(
                                new LocalDateTimeDeserializer(DATE_TIME),
                                new LocalDateDeserializer(DATE),
                                new LocalTimeDeserializer(TIME));
    }
}
