package com.example.evaluationservice.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** 独立评测服务配置（{@code app.evaluate.service.*}）。 */
@Data
@Component
@ConfigurationProperties(prefix = "app.evaluate.service")
public class EvaluationServiceProperties {

    /**
     * 服务间调用令牌；单体与评测服务都必须配置同一个值（环境变量 {@code EVALUATE_SERVICE_TOKEN}）。
     *
     * <p>留空时接口不校验调用方令牌，仅建议本机回环联调使用；生产部署必须设置。
     */
    private String token = "";
}
