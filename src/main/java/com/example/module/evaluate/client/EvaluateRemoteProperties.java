package com.example.module.evaluate.client;

import java.time.Duration;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 远程评测服务配置（{@code app.evaluate.remote.*}）
 *
 * <p>对应技术方案 §3.1 的微服务拆分蓝图：默认关闭（单体形态），部署独立 evaluate-service 后打开。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.evaluate.remote")
public class EvaluateRemoteProperties {

    /** 是否启用远程评测（true 时调用独立评测服务，失败自动回退本地） */
    private boolean enabled = false;

    /** 评测服务地址（如 http://127.0.0.1:8081） */
    private String baseUrl = "";

    /**
     * 服务间调用令牌（请求头 {@code X-Evaluation-Token}）
     *
     * <p>环境变量 {@code EVALUATE_SERVICE_TOKEN}；留空不发请求头，评测服务侧应配置同一个值。
     */
    private String token = "";

    /** 单次调用超时：远程评测超时即回退本地，不阻塞提交接口 */
    private Duration timeout = Duration.ofSeconds(10);

    /** 是否在远程失败时回退本地规则评测（默认 true；关掉后失败即报错，用于联调排查） */
    private boolean fallback = true;
}
