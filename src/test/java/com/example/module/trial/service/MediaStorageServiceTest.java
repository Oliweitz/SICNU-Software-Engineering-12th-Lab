package com.example.module.trial.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.common.BizException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

/** 音视频存储的文件名解析测试：防目录穿越与扩展名白名单 */
class MediaStorageServiceTest {

    @TempDir Path tempDir;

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
    @DisplayName("通用目录保存：语音点评落到 media/review/{id} 下，仍受路径穿越校验保护")
    void storeToCustomDirectory() throws Exception {
        MediaStorageService service = new MediaStorageService();
        ReflectionTestUtils.setField(service, "baseDir", tempDir.toString());
        MockMultipartFile file =
                new MockMultipartFile("file", "点评.WAV", "audio/wav", new byte[] {1, 2, 3});

        MediaStorageService.StoredFile stored = service.storeTo(file, "media/review/7", "audio");

        assertTrue(stored.relativePath().startsWith("media/review/7/"), stored.relativePath());
        assertTrue(stored.relativePath().endsWith(".wav"), stored.relativePath());
        assertTrue(Files.isRegularFile(tempDir.resolve(stored.relativePath())));

        assertThrows(
                BizException.class, () -> service.storeTo(file, "../escape", "audio"), "目录穿越必须被拦截");
        assertThrows(
                BizException.class,
                () -> service.storeTo(file, "media/review/7", "video"),
                "视频白名单不接收音频扩展名");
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
