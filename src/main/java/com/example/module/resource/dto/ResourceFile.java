package com.example.module.resource.dto;

import java.nio.file.Path;

/**
 * 教学资源附件（供下载接口流式输出）
 *
 * @param path 物理路径
 * @param contentType 内容类型（由扩展名推断）
 * @param fileName 下载时展示的文件名
 */
public record ResourceFile(Path path, String contentType, String fileName) {}
