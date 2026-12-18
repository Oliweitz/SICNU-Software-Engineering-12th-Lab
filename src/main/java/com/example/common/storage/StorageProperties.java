package com.example.common.storage;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 文件存储配置（application.yml 的 {@code storage.*} 节）
 *
 * <p>存储实现由 {@code storage.type} 决定：{@code local}（本地磁盘，默认，用于课程演示）或 {@code minio} （S3 兼容对象存储）。业务代码只依赖
 * {@link StorageService}，切换实现无需改动。
 *
 * <p>转码配置 {@code storage.transcode.*} 控制上传后的 FFmpeg 后处理：音频统一转 16kHz 单声道 PCM WAV （供本地 ASR
 * 与音量分析使用），视频统一转 H.264/AAC MP4（解决 Safari 无法播放 WebM 的问题）。 未安装 FFmpeg 时自动跳过，原始文件照常可用。
 */
@Data
@Component
@ConfigurationProperties(prefix = "storage")
public class StorageProperties {

    /** 存储实现：local | minio */
    private String type = "local";

    private Local local = new Local();

    private Minio minio = new Minio();

    private Transcode transcode = new Transcode();

    private Limits limits = new Limits();

    /** 本地磁盘存储参数 */
    @Data
    public static class Local {

        /** 存储根目录（相对工程根目录或绝对路径） */
        private String baseDir = "./uploads";
    }

    /** MinIO（S3 兼容）存储参数，{@code storage.type=minio} 时生效 */
    @Data
    public static class Minio {

        /** 服务地址，如 http://127.0.0.1:9000 */
        private String endpoint = "http://127.0.0.1:9000";

        private String accessKey = "";

        private String secretKey = "";

        /** 存储桶名称，不存在时自动创建 */
        private String bucket = "ai-trial";

        /** 区域；留空由 SDK 自动探测 */
        private String region = "";

        /** 回放/转码时的本地缓存目录（对象存储无本地路径，首次访问时下载到此处） */
        private String cacheDir = "./uploads/.minio-cache";
    }

    /** 上传后转码参数 */
    @Data
    public static class Transcode {

        /** 是否开启上传后转码；关闭时不产生任何转码产物 */
        private boolean enabled = true;

        /** FFmpeg 可执行文件路径（默认从 PATH 查找） */
        private String ffmpegPath = "ffmpeg";

        /** 单次转码超时（秒） */
        private int timeoutSeconds = 300;

        /** 视频编码预设，越快 CPU 占用越低 */
        private String preset = "veryfast";

        /** 视频质量（CRF，越小越清晰、体积越大） */
        private String videoCrf = "23";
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
