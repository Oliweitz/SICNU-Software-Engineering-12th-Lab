package com.example.common.storage;

import com.example.common.BizException;
import com.example.common.ResultCode;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.UUID;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

/**
 * 上传文件的公共校验与路径生成规则
 *
 * <p>本地磁盘与对象存储（MinIO）必须使用同一套白名单、体积上限与路径规范：落盘文件名一律由服务端生成 （UUID + 扩展名），不使用用户提供的文件名，避免路径注入与同名覆盖。
 */
public final class MediaUploadPolicy {

    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyy-MM");

    private MediaUploadPolicy() {}

    /**
     * 校验上传文件并返回扩展名
     *
     * @param kind 媒体类型（决定扩展名白名单与体积上限）
     * @param file 上传文件
     * @param limits 体积上限配置
     * @return 小写扩展名（不含点）
     */
    public static String validate(
            MediaKind kind, MultipartFile file, StorageProperties.Limits limits) {
        if (file == null || file.isEmpty()) {
            throw new BizException(ResultCode.BAD_REQUEST, "上传文件为空");
        }
        String extension = extensionOf(originalName(file));
        if (!kind.supportsExtension(extension)) {
            String message =
                    switch (kind) {
                        case AUDIO -> "音频仅支持 " + kind.getExtensions() + " 格式";
                        case VIDEO -> "视频仅支持 " + kind.getExtensions() + " 格式";
                        case BOARD -> "板书截图仅支持 " + kind.getExtensions() + " 格式";
                        case RESOURCE -> "附件仅支持 " + kind.getExtensions() + " 格式";
                    };
            throw new BizException(ResultCode.BAD_REQUEST, message);
        }
        if (!kind.supportsContentType(file.getContentType())) {
            throw new BizException(ResultCode.BAD_REQUEST, "文件内容类型与所选媒体类型不匹配");
        }
        long limit =
                switch (kind) {
                    case AUDIO -> limits.getMaxAudioBytes();
                    case VIDEO -> limits.getMaxVideoBytes();
                    case BOARD -> limits.getMaxImageBytes();
                    case RESOURCE -> limits.getMaxResourceBytes();
                };
        if (file.getSize() > limit) {
            throw new BizException(
                    ResultCode.BAD_REQUEST, "文件超过大小上限：" + Math.round(limit / 1024.0 / 1024) + "MB");
        }
        return extension;
    }

    /** 原始文件名（仅用于展示，已去除路径成分） */
    public static String originalName(MultipartFile file) {
        return StringUtils.cleanPath(
                file.getOriginalFilename() == null ? "" : file.getOriginalFilename());
    }

    /** 生成服务端相对路径：分类/年-月/UUID.扩展名 */
    public static String relativePath(String category, String extension) {
        return String.join(
                "/",
                sanitizeCategory(category),
                YearMonth.now().format(MONTH),
                UUID.randomUUID() + "." + extension);
    }

    /** 分类目录只允许字母、数字、连字符与下划线，杜绝通过 category 注入路径 */
    public static String sanitizeCategory(String category) {
        String value = StringUtils.hasText(category) ? category.trim() : "misc";
        if (!value.matches("[A-Za-z0-9_-]{1,40}")) {
            throw new BizException(ResultCode.BAD_REQUEST, "非法的存储分类");
        }
        return value;
    }

    /** 取小写扩展名（不含点）；无扩展名返回空串 */
    public static String extensionOf(String fileName) {
        int dot = fileName.lastIndexOf('.');
        if (dot < 0 || dot == fileName.length() - 1) {
            return "";
        }
        return fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}
