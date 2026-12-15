package com.example.common.storage;

import com.example.common.BizException;
import com.example.common.ResultCode;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

/**
 * 本地磁盘存储实现（{@code storage.type=local}）
 *
 * <p>目录结构：{@code <baseDir>/<category>/<yyyy-MM>/<uuid>.<ext>}，落库存**相对路径**。 两道防护：
 *
 * <ol>
 *   <li>写入时文件名完全由服务端生成（UUID + 白名单扩展名），用户提供的文件名只用于展示；
 *   <li>读取时 {@code normalize()} 后必须仍位于根目录内（{@code startsWith} 校验），防路径穿越。
 * </ol>
 */
@Slf4j
@Service
@ConditionalOnProperty(name = "storage.type", havingValue = "local", matchIfMissing = true)
public class LocalDiskStorageService implements StorageService {

    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyy-MM");

    private final Path root;

    private final StorageProperties properties;

    public LocalDiskStorageService(StorageProperties properties) {
        this.properties = properties;
        this.root = Paths.get(properties.getLocal().getBaseDir()).toAbsolutePath().normalize();
        log.info("本地文件存储根目录：{}", root);
    }

    @Override
    public StoredFile store(MediaKind kind, String category, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BizException(ResultCode.BAD_REQUEST, "上传文件为空");
        }
        String originalName =
                StringUtils.cleanPath(
                        file.getOriginalFilename() == null ? "" : file.getOriginalFilename());
        String extension = extensionOf(originalName);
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
                    case AUDIO -> properties.getLimits().getMaxAudioBytes();
                    case VIDEO -> properties.getLimits().getMaxVideoBytes();
                    case BOARD -> properties.getLimits().getMaxImageBytes();
                    case RESOURCE -> properties.getLimits().getMaxResourceBytes();
                };
        if (file.getSize() > limit) {
            throw new BizException(
                    ResultCode.BAD_REQUEST, "文件超过大小上限：" + Math.round(limit / 1024.0 / 1024) + "MB");
        }

        String safeCategory = sanitizeCategory(category);
        String relativePath =
                String.join(
                        "/",
                        safeCategory,
                        YearMonth.now().format(MONTH),
                        UUID.randomUUID() + "." + extension);
        Path target = resolveWithinRoot(relativePath);
        try {
            Files.createDirectories(target.getParent());
            try (InputStream in = file.getInputStream()) {
                Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            log.error("写入上传文件失败：path={}", relativePath, e);
            throw new BizException(ResultCode.INTERNAL_ERROR, "文件保存失败：" + e.getMessage());
        }
        return new StoredFile(relativePath, file.getSize(), file.getContentType(), originalName);
    }

    @Override
    public Path locate(String relativePath) {
        if (!StringUtils.hasText(relativePath)) {
            throw new BizException(ResultCode.NOT_FOUND, "文件不存在");
        }
        Path path = resolveWithinRoot(relativePath);
        if (!Files.isRegularFile(path)) {
            throw new BizException(ResultCode.NOT_FOUND, "文件不存在");
        }
        return path;
    }

    @Override
    public byte[] read(String relativePath) {
        Path path = locate(relativePath);
        try {
            long size = Files.size(path);
            long limit = properties.getLimits().getMaxAudioBytes();
            if (size > limit) {
                throw new BizException(
                        ResultCode.BAD_REQUEST,
                        "音频超过语音识别上限：" + Math.round(limit / 1024.0 / 1024) + "MB");
            }
            return Files.readAllBytes(path);
        } catch (IOException e) {
            throw new BizException(ResultCode.INTERNAL_ERROR, "读取文件失败：" + e.getMessage());
        }
    }

    @Override
    public boolean delete(String relativePath) {
        try {
            return Files.deleteIfExists(resolveWithinRoot(relativePath));
        } catch (IOException e) {
            log.warn("删除文件失败：path={}", relativePath, e);
            return false;
        }
    }

    /** 解析并校验路径必须落在根目录内 */
    private Path resolveWithinRoot(String relativePath) {
        Path resolved = root.resolve(relativePath).normalize();
        if (!resolved.startsWith(root)) {
            // 典型载荷：../../etc/passwd、..\\windows\\win.ini
            log.warn("拦截疑似路径穿越的存储访问：{}", relativePath);
            throw new BizException(ResultCode.BAD_REQUEST, "非法的文件路径");
        }
        return resolved;
    }

    /** 分类目录只允许字母、数字、连字符与下划线，杜绝通过 category 注入路径 */
    private String sanitizeCategory(String category) {
        String value = StringUtils.hasText(category) ? category.trim() : "misc";
        if (!value.matches("[A-Za-z0-9_-]{1,40}")) {
            throw new BizException(ResultCode.BAD_REQUEST, "非法的存储分类");
        }
        return value;
    }

    private String extensionOf(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot < 0 || dot == fileName.length() - 1 ? "" : fileName.substring(dot + 1);
    }
}
