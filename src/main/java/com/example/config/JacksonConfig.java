package com.example.config;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.ext.javatime.deser.LocalDateDeserializer;
import tools.jackson.databind.ext.javatime.deser.LocalDateTimeDeserializer;
import tools.jackson.databind.ext.javatime.deser.LocalTimeDeserializer;
import tools.jackson.databind.ext.javatime.ser.LocalDateSerializer;
import tools.jackson.databind.ext.javatime.ser.LocalDateTimeSerializer;
import tools.jackson.databind.ext.javatime.ser.LocalTimeSerializer;
import tools.jackson.databind.module.SimpleModule;

/**
 * Jackson 时间格式配置
 *
 * <p>Spring Boot 4 默认使用 Jackson 3（tools.jackson），JSR-310 的 java.time 支持已内置于 jackson-databind，无需再注册
 * JavaTimeModule；这里通过 {@link SimpleModule} 统一为 {@code yyyy-MM-dd HH:mm:ss}，与数据库 DATETIME、前端 Element
 * Plus 的 value-format、日志中心的展示 口径保持一致。
 */
@Configuration
public class JacksonConfig {

    private static final DateTimeFormatter DATE_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    @Bean
    public JsonMapperBuilderCustomizer jsr310DateTimeCustomizer() {
        SimpleModule dateTimeModule = new SimpleModule("aiTrialDateTimeFormats");
        dateTimeModule.addSerializer(LocalDateTime.class, new LocalDateTimeSerializer(DATE_TIME));
        dateTimeModule.addSerializer(LocalDate.class, new LocalDateSerializer(DATE));
        dateTimeModule.addSerializer(LocalTime.class, new LocalTimeSerializer(TIME));
        dateTimeModule.addDeserializer(
                LocalDateTime.class, new LocalDateTimeDeserializer(DATE_TIME));
        dateTimeModule.addDeserializer(LocalDate.class, new LocalDateDeserializer(DATE));
        dateTimeModule.addDeserializer(LocalTime.class, new LocalTimeDeserializer(TIME));
        return builder -> builder.addModule(dateTimeModule);
    }
}
