package com.example.common.storage;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 文件存储配置（application.yml 的 {@code storage.*} 节）
 *
 * <p>课程设计阶段使用**本地磁盘模拟对象存储**（技术方案 §3.2「文件存储」）：接口层为 {@link StorageService}，换取 MinIO / OSS 实现时业务代码零改动。
 */
@Data
@Component
@ConfigurationProperties(prefix = "storage")
public class StorageProperties {

    /** 存储实现：目前只支持 local */
    private String type = "local";

    private Local local = new Local();

    private Limits limits = new Limits();

    /** 本地磁盘存储参数 */
    @Data
    public static class Local {

        /** 存储根目录（相对工程根目录或绝对路径） */
        private String baseDir = "./uploads";
    }

    /** 上传体积上限（按媒体类型分别限制） */
    @Data
    public static class Limits {

        /** 音频上限：默认 20MB（16kHz 单声道 WAV 约 10 分钟） */
        private long maxAudioBytes = 20L * 1024 * 1024;

        /** 视频上限：默认 200MB */
        private long maxVideoBytes = 200L * 1024 * 1024;

        /** 板书截图上限：默认 10MB */
        private long maxImageBytes = 10L * 1024 * 1024;

        /** 教学资源附件上限：默认 50MB */
        private long maxResourceBytes = 50L * 1024 * 1024;
    }
}
