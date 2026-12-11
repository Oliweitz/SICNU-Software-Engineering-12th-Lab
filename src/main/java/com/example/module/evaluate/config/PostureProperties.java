package com.example.module.evaluate.config;

import java.time.Duration;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** 教姿教态评测配置（application.yml 的 {@code app.posture.*} 节） */
@Data
@Component
@ConfigurationProperties(prefix = "app.posture")
public class PostureProperties {

    /**
     * 是否启用姿态评测
     *
     * <p>默认关闭：需要先部署关键点识别服务并在 {@code endpoint} 配置地址后打开， 否则姿态维度不参与评测（引擎按剩余权重归一化，不影响总分）。
     */
    private boolean enabled = false;

    /** 关键点识别服务地址（POST 视频文件，返回关键点 JSON） */
    private String endpoint = "";

    /** Bearer Token（可选，云端服务需要） */
    private String token = "";

    /** 单次识别超时 */
    private Duration timeout = Duration.ofSeconds(120);
}
