package com.example.module.evaluate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 维度契约的 JSON 形态：远程评测请求按文档使用小写键，同时兼容旧枚举名。 */
class DimensionJsonTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("dimensionWeights 序列化为文档小写键，且可往返反序列化")
    void serializesAndParsesContractKeys() throws Exception {
        TrialContext context =
                TrialContext.builder()
                        .taskId(8L)
                        .scriptText("[导入]同学们好")
                        .dimensionWeights(Map.of(Dimension.CONTENT, 60, Dimension.TIME, 40))
                        .build();

        String json = objectMapper.writeValueAsString(context);
        JsonNode weights = objectMapper.readTree(json).path("dimensionWeights");

        assertTrue(weights.has("content"));
        assertTrue(weights.has("time"));
        assertEquals(60, weights.path("content").asInt());
        assertEquals(
                Map.of(Dimension.CONTENT, 60, Dimension.TIME, 40),
                objectMapper.readValue(json, TrialContext.class).getDimensionWeights());
    }

    @Test
    @DisplayName("反序列化兼容历史枚举名 CONTENT")
    void parsesLegacyEnumName() throws Exception {
        TrialContext context =
                objectMapper.readValue(
                        "{\"dimensionWeights\":{\"CONTENT\":25,\"expression\":25}}",
                        TrialContext.class);

        assertEquals(
                Map.of(Dimension.CONTENT, 25, Dimension.EXPRESSION, 25),
                context.getDimensionWeights());
    }
}
