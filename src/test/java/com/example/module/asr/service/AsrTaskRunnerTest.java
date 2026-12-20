package com.example.module.asr.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.common.BizException;
import com.example.common.ResultCode;
import com.example.common.storage.MediaKind;
import com.example.common.storage.StorageService;
import com.example.common.storage.StoredFile;
import com.example.module.asr.client.AsrClient;
import com.example.module.asr.config.AsrProperties;
import com.example.module.asr.dto.AsrTranscriptVO;
import com.example.module.asr.entity.AsrTask;
import com.example.module.trial.entity.Trial;
import com.example.module.trial.mapper.TrialMapper;
import com.example.module.trial.service.TrialService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.multipart.MultipartFile;

class AsrTaskRunnerTest {

    private static final String AUDIO_PATH = "trial-media/2026-12/demo.wav";

    private InMemoryAsrTaskMapper store;
    private AsrTask task;
    private Trial trial;
    private AsrProperties properties;
    private AtomicInteger asrCalls;
    private AtomicInteger reportCalls;
    private AsrClient asrClient;
    private StorageService storageService;

    @BeforeEach
    void setUp() {
        store = new InMemoryAsrTaskMapper();
        task =
                AsrTask.builder()
                        .id(1L)
                        .trialId(10L)
                        .userId(20L)
                        .audioPath(AUDIO_PATH)
                        .status(AsrTask.PENDING)
                        .reportRefreshed(false)
                        .attempts(0)
                        .build();
        store.put(task);
        trial = new Trial();
        trial.setId(10L);
        trial.setAudioPath(AUDIO_PATH);
        properties = new AsrProperties();
        properties.setAudioReadyTimeout(Duration.ZERO);
        asrCalls = new AtomicInteger();
        reportCalls = new AtomicInteger();
        asrClient =
                new AsrClient(properties, new ObjectMapper()) {
                    @Override
                    public AsrTranscriptVO transcribe(byte[] wav, String language) {
                        asrCalls.incrementAndGet();
                        return new AsrTranscriptVO("同学们好，今天学习分数。", 8.0, 0.5, language);
                    }
                };
        Map<String, byte[]> files = new HashMap<>();
        files.put(AUDIO_PATH, waveBytes());
        storageService = storage(files);
    }

    @Test
    @DisplayName("转写成功后保存文本与元数据，刷新报告并进入 SUCCEEDED")
    void transcribesAndRefreshesReport() {
        runner(trialService(false)).run(task.getId());

        assertEquals(AsrTask.SUCCEEDED, task.getStatus());
        assertEquals("同学们好，今天学习分数。", task.getTranscriptText());
        assertEquals(8.0, task.getAudioSeconds());
        assertEquals(0.5, task.getInferenceSeconds());
        assertTrue(task.getReportRefreshed());
        assertEquals(1, task.getAttempts());
        assertEquals(1, asrCalls.get());
        assertEquals(1, reportCalls.get());
    }

    @Test
    @DisplayName("音频已替换：旧任务 FAILED，不调用 ASR，也不刷新报告")
    void rejectsStaleAudio() {
        trial.setAudioPath("trial-media/2026-12/replaced.wav");

        runner(trialService(false)).run(task.getId());

        assertEquals(AsrTask.FAILED, task.getStatus());
        assertTrue(task.getErrorMessage().contains("音频已替换"));
        assertFalse(task.getReportRefreshed());
        assertEquals(0, asrCalls.get());
        assertEquals(0, reportCalls.get());
    }

    @Test
    @DisplayName("已有转写文本的重试直接刷新报告，不读取音频、不重复转写")
    void reusesTranscriptAfterReportFailure() {
        task.setTranscriptText("已经识别好的文本");
        task.setAudioSeconds(8.0);
        task.setInferenceSeconds(0.5);
        storageService = storage(Map.of());

        runner(trialService(false)).run(task.getId());

        assertEquals(AsrTask.SUCCEEDED, task.getStatus());
        assertEquals(0, asrCalls.get());
        assertEquals(1, reportCalls.get());
    }

    @Test
    @DisplayName("报告刷新失败会保留转写；重试后只补报告且最终成功")
    void reportFailureCanRetryWithoutSecondTranscription() {
        AsrTaskRunner runner = runner(trialService(true));

        runner.run(task.getId());
        assertEquals(AsrTask.FAILED, task.getStatus());
        assertEquals("同学们好，今天学习分数。", task.getTranscriptText());
        assertEquals(1, asrCalls.get());

        store.proxy().retry(task.getId());
        runner.run(task.getId());

        assertEquals(AsrTask.SUCCEEDED, task.getStatus());
        assertEquals(1, asrCalls.get());
        assertEquals(2, reportCalls.get());
        assertEquals(2, task.getAttempts());
    }

    private AsrTaskRunner runner(TrialService trialService) {
        TrialMapper trialMapper =
                (TrialMapper)
                        Proxy.newProxyInstance(
                                TrialMapper.class.getClassLoader(),
                                new Class<?>[] {TrialMapper.class},
                                (proxy, method, args) -> {
                                    if (method.getName().equals("selectById")) return trial;
                                    if (method.getName().equals("toString"))
                                        return "StubTrialMapper";
                                    throw new UnsupportedOperationException(method.getName());
                                });
        return new AsrTaskRunner(
                store.proxy(), trialMapper, storageService, properties, asrClient, trialService);
    }

    private TrialService trialService(boolean failFirstReport) {
        return (TrialService)
                Proxy.newProxyInstance(
                        TrialService.class.getClassLoader(),
                        new Class<?>[] {TrialService.class},
                        (proxy, method, args) -> {
                            if (method.getName().equals("reEvaluateInternal")) {
                                int call = reportCalls.incrementAndGet();
                                if (failFirstReport && call == 1) {
                                    throw new BizException(ResultCode.INTERNAL_ERROR, "报告暂时无法保存");
                                }
                                return null;
                            }
                            if (method.getName().equals("toString")) return "StubTrialService";
                            throw new UnsupportedOperationException(method.getName());
                        });
    }

    private static StorageService storage(Map<String, byte[]> files) {
        return new StorageService() {
            @Override
            public StoredFile store(MediaKind kind, String category, MultipartFile file) {
                throw new UnsupportedOperationException("本用例不应上传文件");
            }

            @Override
            public Path locate(String relativePath) {
                throw new UnsupportedOperationException("本用例不应定位文件");
            }

            @Override
            public byte[] read(String relativePath) {
                byte[] bytes = files.get(relativePath);
                if (bytes == null) throw new BizException(ResultCode.NOT_FOUND, "音频不存在");
                return bytes;
            }

            @Override
            public boolean delete(String relativePath) {
                return files.remove(relativePath) != null;
            }

            @Override
            public boolean exists(String relativePath) {
                return files.containsKey(relativePath);
            }
        };
    }

    private static byte[] waveBytes() {
        return new byte[] {'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'A', 'V', 'E'};
    }
}
