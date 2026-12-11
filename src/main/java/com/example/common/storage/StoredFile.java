package com.example.common.storage;

/**
 * 存储结果（不可变）
 *
 * @param relativePath 相对存储根目录的路径（形如 {@code trial-media/2026-12/3f2a....wav}），落库只存该相对路径， 便于整体迁移存储目录
 * @param sizeBytes 实际字节数
 * @param contentType 媒体类型
 * @param originalFileName 原始文件名（仅用于展示，不参与路径计算）
 */
public record StoredFile(
        String relativePath, long sizeBytes, String contentType, String originalFileName) {}
