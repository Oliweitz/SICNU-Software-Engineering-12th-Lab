package com.example.module.asr.config;

import java.time.Duration;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** 本地 ASR sidecar 配置（application.yml 的 {@code app.asr.*} 节）。 */
@Data
@Component
@ConfigurationProperties(prefix = "app.asr")
public class AsrProperties {

    /** 是否启用语音转写接口 */
    private boolean enabled = true;

    /** SenseVoice sidecar 地址（仅监听本机） */
    private String baseUrl = "http://127.0.0.1:8765";

    /** Bearer Token，必须与 sidecar 的 ASR_TOKEN 一致；留空视为未配置，转写接口不可用（见安全报告 3.12.2） */
    private String token = "";

    /** 单次转写超时 */
    private Duration timeout = Duration.ofSeconds(30);

    /** 非 WAV 音频等待 FFmpeg 派生产物的最长时间；超时后任务失败并可重试 */
    private Duration audioReadyTimeout = Duration.ofSeconds(90);

    /** 允许上传的最大音频字节数 */
    private long maxBytes = 10L * 1024 * 1024;

    /** 识别语言：zh / en / yue / ja / ko（SenseVoice 支持多语种，评测默认按普通话） */
    private String language = "zh";
}
