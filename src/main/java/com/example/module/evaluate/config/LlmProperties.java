package com.example.module.evaluate.config;

import java.time.Duration;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** 大模型评测配置（application.yml 的 {@code evaluate.llm.*} 节）。 */
@Data
@Component
@ConfigurationProperties(prefix = "evaluate.llm")
public class LlmProperties {

    /** 是否启用大模型评测；关闭时 LlmEvaluator 不注册，评测退回规则引擎 */
    private boolean enabled = false;

    /** OpenAI 兼容接口地址，如 https://api.deepseek.com/v1 */
    private String baseUrl = "";

    /** API Key；本地兼容服务可留空 */
    private String apiKey = "";

    /** 模型名 */
    private String model = "deepseek-chat";

    /** 单次评测超时 */
    private Duration timeout = Duration.ofSeconds(20);

    /** 送入大模型的试讲稿最大字数，避免超出上下文 */
    private int maxScriptChars = 6000;
}
