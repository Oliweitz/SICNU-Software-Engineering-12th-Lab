package com.example.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

/**
 * 远程评测配置前缀回归测试
 *
 * <p>{@code EvaluateRemoteProperties} 绑定 {@code app.evaluate.remote}，此前 application.yml 把配置写在顶层
 * {@code evaluate.remote}，导致环境变量开关静默失效。这里直接解析 YAML，确保键位不再漂移。
 */
class EvaluationRemoteConfigTest {

    @Test
    @DisplayName("远程评测配置位于 app.evaluate.remote，并包含令牌开关")
    void remoteEvaluationPropertiesUseBoundPrefix() throws IOException {
        List<PropertySource<?>> sources =
                new YamlPropertySourceLoader()
                        .load("application", new ClassPathResource("application.yml"));
        Map<String, Object> properties = new HashMap<>();
        for (PropertySource<?> source : sources) {
            @SuppressWarnings("unchecked")
            Map<String, Object> sourceValues = (Map<String, Object>) source.getSource();
            properties.putAll(sourceValues);
        }

        assertTrue(properties.containsKey("app.evaluate.remote.enabled"));
        assertTrue(properties.containsKey("app.evaluate.remote.base-url"));
        assertTrue(properties.containsKey("app.evaluate.remote.token"));
        assertFalse(properties.containsKey("evaluate.remote.enabled"));
        assertEquals(
                "${EVALUATE_REMOTE_ENABLED:false}",
                String.valueOf(properties.get("app.evaluate.remote.enabled")));
    }
}
