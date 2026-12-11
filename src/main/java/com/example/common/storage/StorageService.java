package com.example.common.storage;

import java.nio.file.Path;
import org.springframework.web.multipart.MultipartFile;

/**
 * 文件存储抽象（技术方案 §3.2「文件存储」：本地磁盘模拟对象存储，接口层预留 MinIO 抽象）
 *
 * <p>业务侧只依赖本接口：{@code trial} 的试讲音视频、后续的语音点评都走同一套存取逻辑。 换 MinIO / OSS 时新增一个实现类即可，业务代码零改动。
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
}
