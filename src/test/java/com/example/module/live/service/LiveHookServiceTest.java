package com.example.module.live.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.common.storage.StorageService;
import com.example.common.storage.StoredFile;
import com.example.module.live.config.LiveProperties;
import com.example.module.live.support.LivePushToken;
import com.example.module.trial.entity.Trial;
import com.example.module.trial.mapper.TrialMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.multipart.MultipartFile;

/** SRS http_hooks 回调：推流鉴权与 DVR 录制归档（手写桩，不依赖数据库 / Spring） */
class LiveHookServiceTest {

    private static final String SECRET = "hook-test-secret";

    private final ObjectMapper objectMapper = new ObjectMapper();

    @TempDir Path tempDir;

    private LiveProperties properties() {
        LiveProperties properties = new LiveProperties();
        properties.setPushTokenSecret(SECRET);
        properties.setRecordingsDir(tempDir.toString());
        return properties;
    }

    @Test
    @DisplayName("on_publish：携带有效令牌放行；缺令牌 / 过期 / 试讲不存在一律拒绝")
    void onPublishAuthorization() {
        Trial trial = new Trial();
        trial.setId(12L);
        AtomicReference<Trial> stored = new AtomicReference<>(trial);
        LiveHookService service =
                new LiveHookService(
                        properties(), stubTrialMapper(stored), stubStorage(), objectMapper);
        String param = LivePushToken.query(SECRET, 12L, Instant.now().getEpochSecond() + 3600);
        String body =
                """
                {"action":"on_publish","app":"live","stream":"trial-12","param":"?%s","ip":"127.0.0.1"}
                """
                        .formatted(param);

        assertEquals(0, service.onPublish(body).code());

        String expired = LivePushToken.query(SECRET, 12L, Instant.now().getEpochSecond() - 10);
        assertEquals(
                403,
                service.onPublish("{\"stream\":\"trial-12\",\"param\":\"?" + expired + "\"}")
                        .code());
        assertEquals(403, service.onPublish("{\"stream\":\"trial-12\",\"param\":\"\"}").code());
        assertEquals(403, service.onPublish("not-json").code());
        assertEquals(403, service.onPublish("{\"stream\":\"trial-abc\",\"param\":\"x\"}").code());

        stored.set(null);
        assertEquals(403, service.onPublish(body).code(), "试讲不存在应拒绝");
    }

    @Test
    @DisplayName("on_dvr：有效令牌 + 录制文件存在 → 归档进存储并写回 trial.live_recording_path")
    void onDvrArchivesRecording() throws IOException {
        Trial trial = new Trial();
        trial.setId(12L);
        AtomicReference<Trial> stored = new AtomicReference<>(trial);
        StubStorage storage = new StubStorage();
        LiveHookService service =
                new LiveHookService(properties(), stubTrialMapper(stored), storage, objectMapper);

        Path appDir = Files.createDirectories(tempDir.resolve("live"));
        Path source = appDir.resolve("trial-12.1734650000000.mp4");
        Files.writeString(source, "fake-mp4-bytes");
        String param = LivePushToken.query(SECRET, 12L, Instant.now().getEpochSecond() + 3600);
        String body =
                """
                {"action":"on_dvr","app":"live","stream":"trial-12","param":"?%s",
                 "file":"/usr/local/srs/objs/nginx/html/dvr/live/trial-12.1734650000000.mp4"}
                """
                        .formatted(param);

        assertEquals(0, service.onDvr(body).code());

        assertEquals(1, storage.saved.size());
        Map.Entry<String, String> entry = storage.saved.entrySet().iterator().next();
        assertTrue(entry.getKey().startsWith("live-recordings/"), entry.getKey());
        assertTrue(entry.getKey().endsWith(".mp4"), entry.getKey());
        assertEquals("fake-mp4-bytes", entry.getValue());
        assertEquals(entry.getKey(), stored.get().getLiveRecordingPath(), "应写回 trial 表");
        assertFalse(Files.exists(source), "归档后应清理 SRS 源文件");
    }

    @Test
    @DisplayName("on_dvr：令牌无效 / 文件缺失 / 非白名单扩展名时不归档、不抛异常")
    void onDvrSkipsInvalid() throws IOException {
        Trial trial = new Trial();
        trial.setId(12L);
        AtomicReference<Trial> stored = new AtomicReference<>(trial);
        StubStorage storage = new StubStorage();
        LiveHookService service =
                new LiveHookService(properties(), stubTrialMapper(stored), storage, objectMapper);
        String valid = LivePushToken.query(SECRET, 12L, Instant.now().getEpochSecond() + 3600);
        Path appDir = Files.createDirectories(tempDir.resolve("live"));
        Path source = appDir.resolve("trial-12.1.mp4");
        Files.writeString(source, "bytes");

        // 令牌无效
        assertEquals(
                0,
                service.onDvr(
                                "{\"app\":\"live\",\"stream\":\"trial-12\",\"param\":\"\",\"file\":\""
                                        + source
                                        + "\"}")
                        .code());
        // 文件不存在
        assertEquals(
                0,
                service.onDvr(
                                "{\"app\":\"live\",\"stream\":\"trial-12\",\"param\":\"?"
                                        + valid
                                        + "\",\"file\":\"missing.mp4\"}")
                        .code());
        // 非白名单扩展名
        Path evil = appDir.resolve("trial-12.1.sh");
        Files.writeString(evil, "x");
        assertEquals(
                0,
                service.onDvr(
                                "{\"app\":\"live\",\"stream\":\"trial-12\",\"param\":\"?"
                                        + valid
                                        + "\",\"file\":\""
                                        + evil
                                        + "\"}")
                        .code());

        assertTrue(storage.saved.isEmpty(), "均不应归档");
        assertEquals(null, stored.get().getLiveRecordingPath());
        assertEquals(0, service.onDvr("bad-json").code());
        assertEquals(0, service.onUnpublish("{\"stream\":\"trial-12\"}").code());
    }

    /** 手写 TrialMapper 桩：只实现 selectById / updateById，其余方法调用即失败 */
    private TrialMapper stubTrialMapper(AtomicReference<Trial> trial) {
        return (TrialMapper)
                Proxy.newProxyInstance(
                        TrialMapper.class.getClassLoader(),
                        new Class<?>[] {TrialMapper.class},
                        (proxy, method, args) -> {
                            switch (method.getName()) {
                                case "selectById":
                                    return trial.get();
                                case "updateById":
                                    trial.set((Trial) args[0]);
                                    return 1;
                                case "toString":
                                    return "StubTrialMapper";
                                case "hashCode":
                                    return System.identityHashCode(proxy);
                                case "equals":
                                    return proxy == args[0];
                                default:
                                    throw new UnsupportedOperationException(method.getName());
                            }
                        });
    }

    private StubStorage stubStorage() {
        return new StubStorage();
    }

    /** 手写 StorageService 桩：只记录 saveFile 的路径与内容 */
    private static class StubStorage implements StorageService {

        private final Map<String, String> saved = new HashMap<>();

        @Override
        public StoredFile store(
                com.example.common.storage.MediaKind kind, String category, MultipartFile file) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Path locate(String relativePath) {
            throw new UnsupportedOperationException();
        }

        @Override
        public byte[] read(String relativePath) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean delete(String relativePath) {
            return false;
        }

        @Override
        public void saveFile(String relativePath, Path source) {
            try {
                saved.put(relativePath, Files.readString(source));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }
}
