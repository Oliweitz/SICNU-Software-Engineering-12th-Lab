package com.example.gatewayservice.nacos;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Nacos HTTP API 响应解析（服务实例列表 / 配置内容） */
class NacosClientTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("实例列表：只保留 healthy 且 enabled 的 hosts，并解析 ip/port")
    void parsesInstances() {
        String body =
                """
                {"name":"DEFAULT_GROUP@@evaluation-service","hosts":[
                  {"ip":"127.0.0.1","port":8081,"healthy":true,"enabled":true},
                  {"ip":"127.0.0.1","port":8082,"healthy":true,"enabled":true},
                  {"ip":"127.0.0.1","port":8083,"healthy":false,"enabled":true},
                  {"ip":"127.0.0.1","port":8084,"healthy":true,"enabled":false}
                ]}
                """;

        List<NacosClient.Instance> instances = NacosClient.parseInstances(body, objectMapper);

        assertEquals(2, instances.size());
        assertEquals("127.0.0.1:8081", instances.get(0).hostPort());
        assertEquals("127.0.0.1:8082", instances.get(1).hostPort());
    }

    @Test
    @DisplayName("实例列表：空流 / 非 JSON / 无 hosts 返回空列表")
    void parsesInstancesGracefully() {
        assertTrue(NacosClient.parseInstances("{\"hosts\":[]}", objectMapper).isEmpty());
        assertTrue(NacosClient.parseInstances("not-json", objectMapper).isEmpty());
        assertTrue(NacosClient.parseInstances(null, objectMapper).isEmpty());
    }

    @Test
    @DisplayName("配置内容：解析 properties，忽略注释；缺失提示视为空配置")
    void parsesConfigProperties() {
        Map<String, String> parsed =
                NacosClient.parseProperties(
                        """
                        # 网关动态限流（0=不限）
                        rateLimit.evaluation.qps=2
                        other.key = hello
                        """);

        assertEquals("2", parsed.get("rateLimit.evaluation.qps"));
        assertEquals("hello", parsed.get("other.key"));
        assertTrue(NacosClient.parseProperties("config data not exist").isEmpty());
        assertTrue(NacosClient.parseProperties("").isEmpty());
    }
}
