package com.example.common.storage;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.common.BizException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

/** 本地磁盘存储：白名单、体积上限与路径穿越防护 */
class LocalDiskStorageServiceTest {

    @TempDir Path tempDir;

    private StorageProperties properties;

    private LocalDiskStorageService storageService;

    @BeforeEach
    void setUp() {
        properties = new StorageProperties();
        properties.getLocal().setBaseDir(tempDir.toString());
        storageService = new LocalDiskStorageService(properties);
    }

    @Test
    @DisplayName("保存音频：生成 UUID 文件名、落在分类目录下、内容可原样读回")
    void storeAndReadAudio() {
        byte[] content = "fake-wav-bytes".getBytes(StandardCharsets.UTF_8);
        MockMultipartFile file = new MockMultipartFile("file", "试讲.wav", "audio/wav", content);

        StoredFile stored = storageService.store(MediaKind.AUDIO, "trial-media", file);

        assertTrue(stored.relativePath().startsWith("trial-media/"), stored.relativePath());
        assertTrue(stored.relativePath().endsWith(".wav"), stored.relativePath());
        assertFalse(stored.relativePath().contains("试讲"), "落盘路径不得使用用户提供的文件名");
        assertTrue(Files.isRegularFile(tempDir.resolve(stored.relativePath())));
        assertArrayEquals(content, storageService.read(stored.relativePath()));
    }

    @Test
    @DisplayName("拒绝非白名单扩展名：伪装成音频的可执行文件")
    void rejectsDisallowedExtension() {
        MockMultipartFile file =
                new MockMultipartFile("file", "payload.exe", "audio/wav", new byte[] {1, 2, 3});

        BizException error =
                assertThrows(
                        BizException.class,
                        () -> storageService.store(MediaKind.AUDIO, "trial-media", file));

        assertTrue(error.getMessage().contains("音频仅支持"), error.getMessage());
    }

    @Test
    @DisplayName("拒绝超过体积上限的文件")
    void rejectsOversizedFile() {
        properties.getLimits().setMaxAudioBytes(4);
        storageService = new LocalDiskStorageService(properties);
        MockMultipartFile file =
                new MockMultipartFile("file", "big.wav", "audio/wav", new byte[] {1, 2, 3, 4, 5});

        BizException error =
                assertThrows(
                        BizException.class,
                        () -> storageService.store(MediaKind.AUDIO, "trial-media", file));

        assertTrue(error.getMessage().contains("超过大小上限"), error.getMessage());
    }

    @Test
    @DisplayName("路径穿越防护：../../ 与绝对路径都被拒绝")
    void rejectsPathTraversal() {
        assertThrows(BizException.class, () -> storageService.locate("../../windows/win.ini"));
        assertThrows(
                BizException.class, () -> storageService.locate("trial-media/../../../etc/passwd"));
        assertThrows(BizException.class, () -> storageService.locate("/etc/passwd"));
    }

    @Test
    @DisplayName("读取不存在的文件：返回 1004 业务异常而非系统异常")
    void locateMissingFile() {
        BizException error =
                assertThrows(
                        BizException.class,
                        () -> storageService.locate("trial-media/2026-12/none.wav"));

        assertTrue(error.getMessage().contains("文件不存在"), error.getMessage());
    }

    @Test
    @DisplayName("删除文件：存在时删除成功，重复删除返回 false 不抛异常")
    void deleteIsIdempotent() {
        MockMultipartFile file =
                new MockMultipartFile("file", "a.wav", "audio/wav", new byte[] {9, 9});

        StoredFile stored = storageService.store(MediaKind.AUDIO, "trial-media", file);

        assertTrue(storageService.delete(stored.relativePath()));
        assertFalse(storageService.delete(stored.relativePath()));
    }

    @Test
    @DisplayName("转码产物：exists 探测与 saveFile 写入服务端生成的文件")
    void savesDerivedFileAndDetectsExistence() throws Exception {
        Path generated = tempDir.resolve("transcoded-source.wav");
        Files.write(generated, "pcm".getBytes(StandardCharsets.UTF_8));
        try {
            assertFalse(storageService.exists("trial-media/2026-12/a.wav"));

            storageService.saveFile("trial-media/2026-12/a.wav", generated);

            assertTrue(storageService.exists("trial-media/2026-12/a.wav"));
            assertArrayEquals(
                    "pcm".getBytes(StandardCharsets.UTF_8),
                    storageService.read("trial-media/2026-12/a.wav"));
            assertFalse(storageService.exists("../../etc/passwd"), "非法路径一律视为不存在");
        } finally {
            Files.deleteIfExists(generated);
        }
    }

    @Test
    @DisplayName("分类目录非法（含路径分隔符）时拒绝写入")
    void rejectsIllegalCategory() {
        MockMultipartFile file =
                new MockMultipartFile("file", "a.wav", "audio/wav", new byte[] {1});

        assertThrows(
                BizException.class, () -> storageService.store(MediaKind.AUDIO, "../escape", file));
    }

    @Test
    @DisplayName("教学资源附件：PDF 白名单通过并落在 resource-files 分类下")
    void storesResourceAttachment() {
        MockMultipartFile file =
                new MockMultipartFile("file", "教案.pdf", "application/pdf", new byte[] {1, 2, 3});

        StoredFile stored = storageService.store(MediaKind.RESOURCE, "resource-files", file);

        assertTrue(stored.relativePath().startsWith("resource-files/"), stored.relativePath());
        assertTrue(stored.relativePath().endsWith(".pdf"), stored.relativePath());
        assertFalse(stored.relativePath().contains("教案"));
        assertTrue(Files.isRegularFile(tempDir.resolve(stored.relativePath())));
    }

    @Test
    @DisplayName("教学资源附件：拒绝可执行文件并提示附件白名单")
    void rejectsResourceExecutable() {
        MockMultipartFile file =
                new MockMultipartFile("file", "payload.exe", "application/pdf", new byte[] {1});

        BizException error =
                assertThrows(
                        BizException.class,
                        () -> storageService.store(MediaKind.RESOURCE, "resource-files", file));

        assertTrue(error.getMessage().contains("附件仅支持"), error.getMessage());
    }
}
