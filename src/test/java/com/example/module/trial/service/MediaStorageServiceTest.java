package com.example.module.trial.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 音视频存储的文件名解析测试：防目录穿越与扩展名白名单 */
class MediaStorageServiceTest {

    @Test
    @DisplayName("扩展名取最后一段并小写，兼容路径穿越与 Windows 路径")
    void extensionIsSanitized() {
        assertEquals("wav", MediaStorageService.extensionOf("../../evil.WAV"));
        assertEquals("mp4", MediaStorageService.extensionOf("C:\\video\\demo.MP4"));
        assertEquals("", MediaStorageService.extensionOf("noext"));
        assertEquals("", MediaStorageService.extensionOf(null));
        assertEquals("", MediaStorageService.extensionOf("trailing."));
    }

    @Test
    @DisplayName("按扩展名返回正确的播放 Content-Type")
    void contentTypeOfExtension() {
        assertEquals("audio/wav", MediaStorageService.contentTypeOf("wav"));
        assertEquals("audio/mpeg", MediaStorageService.contentTypeOf("mp3"));
        assertEquals("video/mp4", MediaStorageService.contentTypeOf("mp4"));
        assertEquals("video/webm", MediaStorageService.contentTypeOf("webm"));
        assertEquals("application/octet-stream", MediaStorageService.contentTypeOf("exe"));
    }
}
