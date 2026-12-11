package com.example.module.trial.dto;

import java.nio.file.Path;

/**
 * 试讲媒体文件（供下载 / 播放接口流式输出）
 *
 * @param path 物理路径
 * @param contentType 媒体类型（由扩展名推断）
 * @param fileName 下载时展示的文件名
 */
public record TrialMediaFile(Path path, String contentType, String fileName) {}
