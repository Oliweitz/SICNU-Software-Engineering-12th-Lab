package com.example.common.storage;

import java.util.Locale;
import java.util.Set;

/**
 * 媒体类型 + 允许的扩展名白名单
 *
 * <p>上传只认白名单扩展名与 MIME 前缀，避免把可执行文件伪装成音视频落盘后被静态资源路由带出去（安全报告 §4「文件上传攻击面」）。
 */
public enum MediaKind {

    /** 音频：ASR / 教师语音点评 */
    AUDIO(
            "audio",
            Set.of("wav", "mp3", "m4a", "aac", "ogg"),
            Set.of(
                    "audio/wav",
                    "audio/x-wav",
                    "audio/wave",
                    "audio/mpeg",
                    "audio/mp4",
                    "audio/aac",
                    "audio/ogg")),

    /** 视频：试讲录像回放 */
    VIDEO(
            "video",
            Set.of("mp4", "webm", "mov", "mkv"),
            Set.of("video/mp4", "video/webm", "video/quicktime", "video/x-matroska")),

    /** 板书截图：板书呈现维度的字迹整洁度分析 */
    BOARD("board", Set.of("png", "jpg", "jpeg"), Set.of("image/png", "image/jpeg")),

    /** 教学资源附件：教案文档 / 课件 / 压缩包 / 图片 */
    RESOURCE(
            "resource",
            Set.of(
                    "pdf", "doc", "docx", "ppt", "pptx", "xls", "xlsx", "txt", "md", "csv", "zip",
                    "png", "jpg", "jpeg"),
            Set.of(
                    "application/pdf",
                    "application/msword",
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                    "application/vnd.ms-powerpoint",
                    "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                    "application/vnd.ms-excel",
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                    "text/plain",
                    "text/markdown",
                    "text/csv",
                    "application/zip",
                    "image/png",
                    "image/jpeg",
                    "application/octet-stream"));

    private final String code;

    private final Set<String> extensions;

    private final Set<String> contentTypes;

    MediaKind(String code, Set<String> extensions, Set<String> contentTypes) {
        this.code = code;
        this.extensions = extensions;
        this.contentTypes = contentTypes;
    }

    /** 落库与接口参数使用的短码：audio / video */
    public String getCode() {
        return code;
    }

    /** 是否允许该扩展名（大小写不敏感，不含点） */
    public boolean supportsExtension(String extension) {
        return extension != null && extensions.contains(extension.toLowerCase(Locale.ROOT));
    }

    /** 是否允许该 MIME 类型（允许带 codecs 参数，如 {@code audio/wav;codecs=1}） */
    public boolean supportsContentType(String contentType) {
        if (contentType == null || contentType.isBlank()) {
            // 部分浏览器 / curl 不带 Content-Type，此时只以扩展名为准
            return true;
        }
        String base = contentType.split(";")[0].trim().toLowerCase(Locale.ROOT);
        return contentTypes.contains(base);
    }

    public Set<String> getExtensions() {
        return extensions;
    }

    /** 解析接口参数 {@code kind}，非法值抛 400 */
    public static MediaKind fromCode(String code) {
        for (MediaKind kind : values()) {
            if (kind.code.equalsIgnoreCase(code)) {
                return kind;
            }
        }
        throw new com.example.common.BizException(
                com.example.common.ResultCode.BAD_REQUEST, "kind 只能是 audio / video / board");
    }
}
