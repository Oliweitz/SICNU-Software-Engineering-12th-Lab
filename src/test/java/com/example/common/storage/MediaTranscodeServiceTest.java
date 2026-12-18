package com.example.common.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.multipart.MultipartFile;

/** 转码调度：产物旁路探测、跳过条件与 FFmpeg 缺失时的降级 */
class MediaTranscodeServiceTest {

    private StubStorage storage;

    private CountingExecutor executor;

    private StorageProperties properties;

    @BeforeEach
    void setUp() {
        storage = new StubStorage();
        executor = new CountingExecutor();
        properties = new StorageProperties();
        // 指向不存在的可执行文件：模拟未安装 FFmpeg 的机器
        properties.getTranscode().setFfmpegPath("no-such-ffmpeg-binary-for-test");
    }

    @Test
    @DisplayName("转码产物已存在时优先使用（音频 WAV / 视频 MP4）")
    void prefersDerivedWhenPresent() {
        storage.existing.add("trial-media/2026-12/a.wav");
        storage.existing.add("trial-media/2026-12/v.mp4");
        MediaTranscodeService service = new MediaTranscodeService(storage, properties, executor);

        assertEquals(
                "trial-media/2026-12/a.wav",
                service.preferDerivedAudio("trial-media/2026-12/a.mp3"));
        assertEquals(
                "trial-media/2026-12/v.mp4",
                service.preferPlayableVideo("trial-media/2026-12/v.webm"));
    }

    @Test
    @DisplayName("转码产物未就绪时回退原始文件，保证上传后立即可用")
    void fallsBackToOriginal() {
        MediaTranscodeService service = new MediaTranscodeService(storage, properties, executor);

        assertEquals(
                "trial-media/2026-12/a.mp3",
                service.preferDerivedAudio("trial-media/2026-12/a.mp3"));
        assertEquals(
                "trial-media/2026-12/v.webm",
                service.preferPlayableVideo("trial-media/2026-12/v.webm"));
        assertNull(service.preferDerivedAudio(null));
        assertEquals(
                "trial-media/2026-12/a.wav",
                service.preferDerivedAudio("trial-media/2026-12/a.wav"));
    }

    @Test
    @DisplayName("未安装 FFmpeg：不提交转码任务，上传与回放不受影响")
    void skipsWhenFfmpegMissing() {
        MediaTranscodeService service = new MediaTranscodeService(storage, properties, executor);

        service.transcodeAsync("trial-media/2026-12/a.mp3", MediaKind.AUDIO);
        service.transcodeAsync("trial-media/2026-12/v.webm", MediaKind.VIDEO);

        assertFalse(service.isFfmpegAvailable());
        assertEquals(0, executor.count.get());
    }

    @Test
    @DisplayName("已是目标格式、附件类型或关闭转码时不提交任务")
    void skipsWhenNoNeed() {
        MediaTranscodeService service = new MediaTranscodeService(storage, properties, executor);

        service.transcodeAsync("trial-media/2026-12/a.wav", MediaKind.AUDIO);
        service.transcodeAsync("trial-media/2026-12/v.mp4", MediaKind.VIDEO);
        service.transcodeAsync("resource/2026-12/slides.pptx", MediaKind.RESOURCE);

        assertEquals(0, executor.count.get());

        properties.getTranscode().setEnabled(false);
        service.transcodeAsync("trial-media/2026-12/b.mp3", MediaKind.AUDIO);
        assertEquals(0, executor.count.get());
    }

    @Test
    @DisplayName("存储实现不支持探测时安全回退，不抛异常")
    void storageProbeFailureFallsBack() {
        StorageService broken =
                new StubStorage() {
                    @Override
                    public boolean exists(String relativePath) {
                        throw new IllegalStateException("对象存储不可用");
                    }
                };
        MediaTranscodeService service = new MediaTranscodeService(broken, properties, executor);

        assertEquals(
                "trial-media/2026-12/a.mp3",
                service.preferDerivedAudio("trial-media/2026-12/a.mp3"));
    }

    /** 只记录「已存在」路径的存储桩 */
    private static class StubStorage implements StorageService {

        private final Set<String> existing = new HashSet<>();

        @Override
        public StoredFile store(MediaKind kind, String category, MultipartFile file) {
            throw new UnsupportedOperationException("本用例不涉及上传");
        }

        @Override
        public Path locate(String relativePath) {
            throw new UnsupportedOperationException("本用例不涉及文件定位");
        }

        @Override
        public byte[] read(String relativePath) {
            throw new UnsupportedOperationException("本用例不涉及读取");
        }

        @Override
        public boolean delete(String relativePath) {
            return false;
        }

        @Override
        public boolean exists(String relativePath) {
            return existing.contains(relativePath);
        }

        @Override
        public void saveFile(String relativePath, Path source) {
            throw new UnsupportedOperationException("本用例不涉及写入");
        }
    }

    private static class CountingExecutor implements Executor {

        private final AtomicInteger count = new AtomicInteger();

        @Override
        public void execute(Runnable command) {
            count.incrementAndGet();
        }
    }
}
