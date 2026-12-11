package com.example.module.review.dto;

import java.nio.file.Path;

/**
 * 语音点评音频（供播放接口流式输出）
 *
 * @param path 物理路径（已做路径穿越校验）
 * @param contentType 媒体类型（audio/wav 等）
 * @param fileName 播放时的文件名
 */
public record ReviewAudioFile(Path path, String contentType, String fileName) {}
