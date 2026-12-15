package com.example.common.storage;

import java.nio.file.Path;
import org.springframework.web.multipart.MultipartFile;

/**
 * 文件存储抽象（技术方案 §3.2「文件存储」：本地磁盘为默认实现，MinIO 为对象存储实现）
 *
 * <p>业务侧只依赖本接口：{@code trial} 的试讲音视频、语音点评都走同一套存取逻辑。 换 MinIO / OSS 时只切换
 * {@code storage.type}，业务代码零改动。
 */
public interface StorageService {

    /**
     * 保存上传文件
     *
     * @param kind 媒体类型，决定扩展名白名单与体积上限
     * @param category 业务分类目录（如 {@code trial-media}），只允许字母数字与连字符
     * @param file 上传文件
     * @return 相对路径等存储结果（相对路径落库，便于整体迁移存储目录）
     */
    StoredFile store(MediaKind kind, String category, MultipartFile file);

    /**
     * 定位物理文件用于流式下载
     *
     * @param relativePath {@link #store} 返回的相对路径
     * @return 物理路径；越界（路径穿越）或文件不存在时抛业务异常
     */
    Path locate(String relativePath);

    /** 读取全部字节（仅用于体积较小的音频，供 ASR 转写） */
    byte[] read(String relativePath);

    /** 删除文件；不存在时静默返回 false */
    boolean delete(String relativePath);

    /**
     * 判断文件是否存在（转码产物的旁路探测，避免「不存在」时抛异常）
     *
     * <p>默认实现返回 false：未实现该能力的存储视为「无转码产物」，业务自动回退原始文件。
     *
     * @param relativePath 相对路径
     * @return 存在且可读时为 true
     */
    default boolean exists(String relativePath) {
        return false;
    }

    /**
     * 把服务端生成的文件（如 FFmpeg 转码产物）写入存储
     *
     * @param relativePath 目标相对路径（由服务端生成，不接受用户输入的文件名）
     * @param source 本地临时文件
     */
    default void saveFile(String relativePath, Path source) {
        throw new UnsupportedOperationException("当前存储实现不支持写入服务端生成的文件");
    }
}
