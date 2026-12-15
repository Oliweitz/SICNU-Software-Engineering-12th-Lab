package com.example.common.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 转码产物路径推导：同目录同名、仅换扩展名，附件不参与转码 */
class MediaTranscodePathsTest {

    @Test
    @DisplayName("音频转 WAV：mp3/m4a/无扩展名都指向同目录的 .wav")
    void audioDerivedPath() {
        assertEquals(
                "trial-media/2026-12/a.wav",
                MediaTranscodePaths.derivedPath(MediaKind.AUDIO, "trial-media/2026-12/a.mp3"));
        assertEquals(
                "trial-media/2026-12/a.wav",
                MediaTranscodePaths.derivedPath(MediaKind.AUDIO, "trial-media/2026-12/a.m4a"));
        assertEquals(
                "trial-media/2026-12/a.wav",
                MediaTranscodePaths.derivedPath(MediaKind.AUDIO, "trial-media/2026-12/a"));
    }

    @Test
    @DisplayName("视频转 MP4；已是目标格式或附件时不需要转码")
    void videoDerivedPath() {
        assertEquals(
                "trial-media/2026-12/v.mp4",
                MediaTranscodePaths.derivedPath(MediaKind.VIDEO, "trial-media/2026-12/v.webm"));
        assertTrue(MediaTranscodePaths.needsTranscode(MediaKind.VIDEO, "a/movie.mov"));
        assertFalse(MediaTranscodePaths.needsTranscode(MediaKind.VIDEO, "a/movie.mp4"));
        assertFalse(MediaTranscodePaths.needsTranscode(MediaKind.RESOURCE, "a/slides.pptx"));
        assertFalse(MediaTranscodePaths.needsTranscode(MediaKind.AUDIO, "a/voice.wav"));
    }

    @Test
    @DisplayName("扩展名比较忽略大小写；空路径安全返回")
    void edgeCases() {
        assertFalse(MediaTranscodePaths.needsTranscode(MediaKind.AUDIO, "a/VOICE.WAV"));
        assertFalse(MediaTranscodePaths.needsTranscode(MediaKind.AUDIO, ""));
        assertEquals("", MediaTranscodePaths.derivedPath(MediaKind.AUDIO, ""));
        assertEquals("a/b.wav", MediaTranscodePaths.derivedPath(MediaKind.AUDIO, "a/b."));
        assertTrue(MediaTranscodePaths.hasExtension("a/b.MP4", "mp4"));
    }
}
