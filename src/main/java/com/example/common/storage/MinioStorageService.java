package com.example.common.storage;

import com.example.common.BizException;
import com.example.common.ResultCode;
import io.minio.BucketExistsArgs;
import io.minio.GetObjectArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;
import io.minio.StatObjectArgs;
import io.minio.errors.ErrorResponseException;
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
 * MinIO（S3 兼容）存储实现（{@code storage.type=minio}）
 *
 * <p>对象键与本地实现保持同一套相对路径规范（{@code category/yyyy-MM/uuid.ext}），因此业务代码与数据库里 存的是同一种「相对路径」，切换实现不需要迁移数据。
 *
 * <p>回放与转码需要本地 {@link Path}：{@link #locate} 会先把对象下载到 {@code storage.minio.cache-dir}
 * 缓存目录（同一路径只下载一次）。课程演示规模下可接受；生产环境建议改为预签名 URL 直连对象存储。
 */
@Slf4j
@Service
@ConditionalOnProperty(name = "storage.type", havingValue = "minio")
public class MinioStorageService implements StorageService {

    private final StorageProperties properties;

    private final MinioClient client;

    private final Path cacheRoot;

    private volatile boolean bucketReady;

    public MinioStorageService(StorageProperties properties) {
        this.properties = properties;
        StorageProperties.Minio conf = properties.getMinio();
        if (!StringUtils.hasText(conf.getEndpoint())) {
            throw new IllegalStateException("storage.type=minio 时必须配置 storage.minio.endpoint");
        }
        this.client =
                MinioClient.builder()
                        .endpoint(conf.getEndpoint())
                        .credentials(conf.getAccessKey(), conf.getSecretKey())
                        .build();
        this.cacheRoot = Paths.get(conf.getCacheDir()).toAbsolutePath().normalize();
        log.info(
                "MinIO 对象存储已启用：endpoint={}, bucket={}, cacheDir={}",
                conf.getEndpoint(),
                conf.getBucket(),
                cacheRoot);
    }

    @Override
    public StoredFile store(MediaKind kind, String category, MultipartFile file) {
        String extension = MediaUploadPolicy.validate(kind, file, properties.getLimits());
        String relativePath = MediaUploadPolicy.relativePath(category, extension);
        try (InputStream in = file.getInputStream()) {
            upload(relativePath, in, file.getSize(), file.getContentType());
        } catch (IOException e) {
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
        Path cached = resolveWithinCache(relativePath);
        if (Files.isRegularFile(cached)) {
            return cached;
        }
        try {
            Files.createDirectories(cached.getParent());
            try (InputStream in = getObject(relativePath)) {
                Files.copy(in, cached, StandardCopyOption.REPLACE_EXISTING);
            }
            return cached;
        } catch (IOException e) {
            throw new BizException(ResultCode.INTERNAL_ERROR, "读取文件失败：" + e.getMessage());
        }
    }

    @Override
    public byte[] read(String relativePath) {
        if (!StringUtils.hasText(relativePath)) {
            throw new BizException(ResultCode.NOT_FOUND, "文件不存在");
        }
        try (InputStream in = getObject(relativePath)) {
            byte[] content = in.readAllBytes();
            long limit = properties.getLimits().getMaxAudioBytes();
            if (content.length > limit) {
                throw new BizException(
                        ResultCode.BAD_REQUEST,
                        "音频超过语音识别上限：" + Math.round(limit / 1024.0 / 1024) + "MB");
            }
            return content;
        } catch (IOException e) {
            throw new BizException(ResultCode.INTERNAL_ERROR, "读取文件失败：" + e.getMessage());
        }
    }

    @Override
    public boolean delete(String relativePath) {
        if (!StringUtils.hasText(relativePath)) {
            return false;
        }
        try {
            client.removeObject(
                    RemoveObjectArgs.builder().bucket(bucket()).object(relativePath).build());
            return true;
        } catch (Exception e) {
            log.warn("删除对象失败：path={}", relativePath, e);
            return false;
        }
    }

    @Override
    public boolean exists(String relativePath) {
        if (!StringUtils.hasText(relativePath)) {
            return false;
        }
        try {
            client.statObject(
                    StatObjectArgs.builder().bucket(bucket()).object(relativePath).build());
            return true;
        } catch (ErrorResponseException e) {
            return false;
        } catch (Exception e) {
            log.warn("探测对象是否存在失败：path={}, reason={}", relativePath, e.getMessage());
            return false;
        }
    }

    @Override
    public void saveFile(String relativePath, Path source) {
        try (InputStream in = Files.newInputStream(source)) {
            upload(relativePath, in, Files.size(source), contentTypeOf(relativePath));
        } catch (IOException e) {
            throw new BizException(ResultCode.INTERNAL_ERROR, "文件保存失败：" + e.getMessage());
        }
    }

    private void upload(String relativePath, InputStream in, long size, String contentType) {
        try {
            ensureBucket();
            client.putObject(
                    PutObjectArgs.builder().bucket(bucket()).object(relativePath).stream(
                                    in, size, -1)
                            .contentType(
                                    StringUtils.hasText(contentType)
                                            ? contentType
                                            : contentTypeOf(relativePath))
                            .build());
        } catch (Exception e) {
            log.error("上传对象失败：path={}", relativePath, e);
            throw new BizException(ResultCode.INTERNAL_ERROR, "文件保存失败：" + e.getMessage());
        }
    }

    private InputStream getObject(String relativePath) {
        try {
            return client.getObject(
                    GetObjectArgs.builder().bucket(bucket()).object(relativePath).build());
        } catch (ErrorResponseException e) {
            throw new BizException(ResultCode.NOT_FOUND, "文件不存在");
        } catch (Exception e) {
            throw new BizException(ResultCode.INTERNAL_ERROR, "读取文件失败：" + e.getMessage());
        }
    }

    /** 存储桶不存在时自动创建（首次写入懒加载，避免 MinIO 暂时不可用导致应用启动失败） */
    private void ensureBucket() {
        if (bucketReady) {
            return;
        }
        synchronized (this) {
            if (bucketReady) {
                return;
            }
            try {
                String bucket = bucket();
                boolean exists =
                        client.bucketExists(BucketExistsArgs.builder().bucket(bucket).build());
                if (!exists) {
                    MakeBucketArgs.Builder args = MakeBucketArgs.builder().bucket(bucket);
                    if (StringUtils.hasText(properties.getMinio().getRegion())) {
                        args.region(properties.getMinio().getRegion());
                    }
                    client.makeBucket(args.build());
                    log.info("已创建 MinIO 存储桶：{}", bucket);
                }
                bucketReady = true;
            } catch (Exception e) {
                throw new BizException(ResultCode.INTERNAL_ERROR, "对象存储不可用：" + e.getMessage());
            }
        }
    }

    private String bucket() {
        return properties.getMinio().getBucket();
    }

    /** 缓存目录内解析，禁止路径穿越 */
    private Path resolveWithinCache(String relativePath) {
        Path resolved = cacheRoot.resolve(relativePath).normalize();
        if (!resolved.startsWith(cacheRoot)) {
            throw new BizException(ResultCode.BAD_REQUEST, "非法的文件路径");
        }
        return resolved;
    }

    private static String contentTypeOf(String relativePath) {
        String extension = MediaUploadPolicy.extensionOf(relativePath);
        return switch (extension) {
            case "mp4", "m4v" -> "video/mp4";
            case "webm" -> "video/webm";
            case "wav" -> "audio/wav";
            case "mp3" -> "audio/mpeg";
            case "m4a" -> "audio/mp4";
            case "ogg" -> "audio/ogg";
            case "pdf" -> "application/pdf";
            case "png" -> "image/png";
            case "jpg", "jpeg" -> "image/jpeg";
            default -> "application/octet-stream";
        };
    }
}
