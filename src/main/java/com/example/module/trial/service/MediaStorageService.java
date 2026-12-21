package com.example.module.trial.service;

import com.example.common.BizException;
import com.example.common.ResultCode;
import com.example.common.storage.PathSecurity;
import com.example.module.evaluate.support.MediaFileLocator;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

/**
 * 试讲音视频本地存储（迭代 4）
 *
 * <p>演示环境用本地磁盘模拟对象存储：文件落在 {@code storage.local.base-dir}（默认 {@code ./uploads}）下的 {@code
 * media/{trialId}/} 目录，文件名使用 UUID，避免原始文件名中的路径分隔符、中文与重名问题。
 *
 * <p>只接受音视频扩展名白名单；实际大小上限由 {@code spring.servlet.multipart.max-file-size} 控制。
 *
 * <p>同时实现 {@link MediaFileLocator}：评测模块（姿态分析）等只需要把存储相对路径解析成物理路径， **不反向依赖 trial 模块**，保持依赖方向一致。
 */
@Service
public class MediaStorageService implements MediaFileLocator {

    private static final Set<String> AUDIO_EXTENSIONS = Set.of("wav", "mp3", "m4a", "aac", "ogg");

    private static final Set<String> VIDEO_EXTENSIONS = Set.of("mp4", "webm", "mov", "m4v");

    @Value("${storage.local.base-dir:./uploads}")
    private String baseDir;

    /**
     * 保存上传文件
     *
     * @param file 上传文件
     * @param trialId 试讲 id（用于分目录，便于按试讲清理）
     * @param kind {@code audio} 或 {@code video}
     * @return 相对路径等元信息
     */
    public StoredFile store(MultipartFile file, Long trialId, String kind) {
        if (file == null || file.isEmpty()) {
            throw new BizException(ResultCode.BAD_REQUEST, "上传文件为空");
        }
        String extension = extensionOf(file.getOriginalFilename());
        if (!allowed(kind, extension)) {
            throw new BizException(
                    ResultCode.BAD_REQUEST,
                    "不支持的文件类型：仅支持 "
                            + ("audio".equals(kind)
                                    ? "WAV/MP3/M4A/AAC/OGG 音频"
                                    : "MP4/WEBM/MOV/M4V 视频"));
        }

        String relativePath =
                "media/"
                        + trialId
                        + "/"
                        + UUID.randomUUID().toString().replace("-", "")
                        + "."
                        + extension;
        return write(file, relativePath, extension);
    }

    /**
     * 通用保存（迭代 5）：把文件写到指定相对目录，供试讲音视频之外的场景复用（如教师语音点评）
     *
     * @param file 上传文件
     * @param relativeDir 相对目录（如 {@code media/review/12}），由调用方保证业务含义
     * @param kind {@code audio} 或 {@code video}
     * @return 相对路径等元信息
     */
    public StoredFile storeTo(MultipartFile file, String relativeDir, String kind) {
        if (file == null || file.isEmpty()) {
            throw new BizException(ResultCode.BAD_REQUEST, "上传文件为空");
        }
        String extension = extensionOf(file.getOriginalFilename());
        if (!allowed(kind, extension)) {
            throw new BizException(
                    ResultCode.BAD_REQUEST,
                    "不支持的文件类型：仅支持 "
                            + ("audio".equals(kind)
                                    ? "WAV/MP3/M4A/AAC/OGG 音频"
                                    : "MP4/WEBM/MOV/M4V 视频"));
        }
        String dir = StringUtils.hasText(relativeDir) ? relativeDir.trim() : "media/misc";
        String relativePath =
                dir.replaceAll("/+$", "")
                        + "/"
                        + UUID.randomUUID().toString().replace("-", "")
                        + "."
                        + extension;
        return write(file, relativePath, extension);
    }

    /** 落盘（含路径穿越校验），trial 与 review 等场景共用 */
    private StoredFile write(MultipartFile file, String relativePath, String extension) {
        Path target = resolve(relativePath);
        try {
            Path parent = target.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            try (InputStream input = file.getInputStream()) {
                Files.copy(input, target);
            }
        } catch (IOException e) {
            throw new BizException(ResultCode.INTERNAL_ERROR, "音视频保存失败：" + e.getMessage());
        }
        return new StoredFile(relativePath, extension, file.getSize(), contentTypeOf(extension));
    }

    /** 将相对路径解析为受 base-dir 约束的绝对路径，防止目录穿越 */
    public Path resolve(String relativePath) {
        if (!StringUtils.hasText(relativePath)) {
            throw new BizException(ResultCode.NOT_FOUND, "音视频文件不存在");
        }
        Path base = Paths.get(baseDir).toAbsolutePath().normalize();
        return PathSecurity.resolveWithin(base, relativePath, "非法的文件路径");
    }

    /** 删除文件（覆盖上传或清理时用）；不存在或删除失败返回 false，不抛异常 */
    public boolean delete(String relativePath) {
        try {
            return Files.deleteIfExists(resolve(relativePath));
        } catch (IOException | BizException e) {
            return false;
        }
    }

    @Override
    public Path locate(String relativePath) {
        return resolve(relativePath);
    }

    /** 解析扩展名：取最后一段并小写；无扩展名返回空串 */
    public static String extensionOf(String filename) {
        if (!StringUtils.hasText(filename)) {
            return "";
        }
        // 同时兼容 Windows 与 Unix 的路径分隔符，避免 ../../evil.wav 之类输入
        String name = filename.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) {
            return "";
        }
        return name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    public static String contentTypeOf(String extension) {
        return switch (extension) {
            case "mp3" -> "audio/mpeg";
            case "m4a", "aac" -> "audio/aac";
            case "ogg" -> "audio/ogg";
            case "wav" -> "audio/wav";
            case "mp4", "m4v" -> "video/mp4";
            case "webm" -> "video/webm";
            case "mov" -> "video/quicktime";
            default -> "application/octet-stream";
        };
    }

    private static boolean allowed(String kind, String extension) {
        if (!StringUtils.hasText(extension)) {
            return false;
        }
        if ("audio".equals(kind)) {
            return AUDIO_EXTENSIONS.contains(extension);
        }
        if ("video".equals(kind)) {
            return VIDEO_EXTENSIONS.contains(extension);
        }
        return false;
    }

    /** 存储结果：相对路径、扩展名、字节数、Content-Type */
    public record StoredFile(
            String relativePath, String extension, long size, String contentType) {}
}
