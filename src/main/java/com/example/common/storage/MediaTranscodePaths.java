package com.example.common.storage;

/**
 * 转码产物路径推导（纯函数，无 Spring / 无 IO）
 *
 * <p>约定：转码产物与原始文件**同目录同名、仅扩展名不同**（{@code trial-media/2026-12/xx.webm} → {@code
 * trial-media/2026-12/xx.mp4}），因此不需要额外的数据库字段即可旁路探测转码是否完成。
 *
 * <ul>
 *   <li>音频 → 16kHz 单声道 PCM WAV（本地 ASR 与音量分析只接受该格式）
 *   <li>视频 → H.264 / AAC MP4（Safari 不支持 WebM 录音，MP4 全平台可播）
 * </ul>
 */
public final class MediaTranscodePaths {

    private MediaTranscodePaths() {}

    /** 该媒体类型是否需要转码（教学资源附件不转码） */
    public static boolean supports(MediaKind kind) {
        return kind == MediaKind.AUDIO || kind == MediaKind.VIDEO;
    }

    /** 转码目标扩展名：音频 wav、视频 mp4 */
    public static String targetExtension(MediaKind kind) {
        return kind == MediaKind.AUDIO ? "wav" : "mp4";
    }

    /** 是否需要转码：类型支持且当前扩展名不是目标格式 */
    public static boolean needsTranscode(MediaKind kind, String relativePath) {
        if (!supports(kind) || relativePath == null || relativePath.isBlank()) {
            return false;
        }
        return !targetExtension(kind).equalsIgnoreCase(extensionOf(relativePath));
    }

    /** 推导转码产物相对路径；入参非法时原样返回 */
    public static String derivedPath(MediaKind kind, String relativePath) {
        if (!supports(kind) || relativePath == null || relativePath.isBlank()) {
            return relativePath;
        }
        int slash = relativePath.lastIndexOf('/');
        int dot = relativePath.lastIndexOf('.');
        String base = dot > slash ? relativePath.substring(0, dot) : relativePath;
        return base + "." + targetExtension(kind);
    }

    /** 是否为指定扩展名（忽略大小写） */
    public static boolean hasExtension(String relativePath, String extension) {
        return relativePath != null && extension.equalsIgnoreCase(extensionOf(relativePath));
    }

    private static String extensionOf(String path) {
        int slash = path.lastIndexOf('/');
        int dot = path.lastIndexOf('.');
        return dot > slash ? path.substring(dot + 1) : "";
    }
}
