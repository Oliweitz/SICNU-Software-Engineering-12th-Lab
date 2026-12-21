package com.example.common.storage;

import com.example.common.BizException;
import com.example.common.ResultCode;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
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

    private final Path root;

    private final StorageProperties properties;

    public LocalDiskStorageService(StorageProperties properties) {
        this.properties = properties;
        this.root = Paths.get(properties.getLocal().getBaseDir()).toAbsolutePath().normalize();
        log.info("本地文件存储根目录：{}", root);
    }

    @Override
    public StoredFile store(MediaKind kind, String category, MultipartFile file) {
        String extension = MediaUploadPolicy.validate(kind, file, properties.getLimits());
        String relativePath = MediaUploadPolicy.relativePath(category, extension);
        Path target = resolveWithinRoot(relativePath);
        try {
            Path parent = target.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            try (InputStream in = file.getInputStream()) {
                Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            log.error("写入上传文件失败：path={}", relativePath, e);
            throw new BizException(ResultCode.INTERNAL_ERROR, "文件保存失败：" + e.getMessage());
        }
        return new StoredFile(
                relativePath,
                file.getSize(),
                file.getContentType(),
                MediaUploadPolicy.originalName(file));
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

    @Override
    public boolean exists(String relativePath) {
        if (!StringUtils.hasText(relativePath)) {
            return false;
        }
        try {
            return Files.isRegularFile(resolveWithinRoot(relativePath));
        } catch (BizException e) {
            // 路径穿越等非法路径一律视为不存在
            return false;
        }
    }

    @Override
    public void saveFile(String relativePath, Path source) {
        Path target = resolveWithinRoot(relativePath);
        try {
            Path parent = target.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            log.error("写入服务端生成文件失败：path={}", relativePath, e);
            throw new BizException(ResultCode.INTERNAL_ERROR, "文件保存失败：" + e.getMessage());
        }
    }

    /** 解析并校验路径必须落在根目录内（统一走 {@link PathSecurity}） */
    private Path resolveWithinRoot(String relativePath) {
        try {
            return PathSecurity.resolveWithin(root, relativePath, "非法的文件路径");
        } catch (BizException e) {
            // 典型载荷：../../etc/passwd、..\\windows\\win.ini
            log.warn("拦截疑似路径穿越的存储访问：{}", relativePath);
            throw e;
        }
    }
}
