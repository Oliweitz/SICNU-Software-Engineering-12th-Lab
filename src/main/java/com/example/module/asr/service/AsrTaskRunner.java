package com.example.module.asr.service;

import com.example.common.BizException;
import com.example.common.ResultCode;
import com.example.common.storage.MediaTranscodePaths;
import com.example.common.storage.StorageService;
import com.example.module.asr.client.AsrClient;
import com.example.module.asr.config.AsrProperties;
import com.example.module.asr.dto.AsrTranscriptVO;
import com.example.module.asr.entity.AsrTask;
import com.example.module.asr.mapper.AsrTaskMapper;
import com.example.module.trial.entity.Trial;
import com.example.module.trial.mapper.TrialMapper;
import com.example.module.trial.service.TrialService;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** 执行一次 ASR 状态迁移：PENDING → RUNNING → SUCCEEDED / FAILED。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AsrTaskRunner {

    private static final long TRANSCODE_POLL_MILLIS = 250;

    private final AsrTaskMapper asrTaskMapper;

    private final TrialMapper trialMapper;

    private final StorageService storageService;

    private final AsrProperties asrProperties;

    private final AsrClient asrClient;

    private final TrialService trialService;

    public void run(Long taskId) {
        AsrTask task = taskId == null ? null : asrTaskMapper.selectById(taskId);
        if (task == null || !AsrTask.PENDING.equals(task.getStatus())) {
            return;
        }
        if (asrTaskMapper.claim(taskId) == 0) {
            return;
        }
        task.setStatus(AsrTask.RUNNING);
        try {
            execute(task);
            // 报告生成后再次检查，尽量缩短“执行期间换音频”的竞争窗口。
            ensureCurrentAudio(task);
            if (asrTaskMapper.markSucceeded(taskId) > 0) {
                log.info("ASR 异步任务完成并已刷新报告：taskId={}, trialId={}", taskId, task.getTrialId());
            }
        } catch (Exception e) {
            String message = errorMessage(e);
            asrTaskMapper.markFailed(taskId, message);
            log.warn(
                    "ASR 异步任务失败：taskId={}, trialId={}, reason={}",
                    taskId,
                    task.getTrialId(),
                    message);
        }
    }

    private void execute(AsrTask task) {
        if (!asrProperties.isEnabled()) {
            throw new BizException(ResultCode.BUSINESS_ERROR, "语音识别功能未启用");
        }
        ensureCurrentAudio(task);

        // 上次已完成转写、只是报告刷新失败时，直接复用文本，避免重复调用慢模型。
        if (!StringUtils.hasText(task.getTranscriptText())) {
            String audioPath = awaitWaveAudio(task.getAudioPath());
            byte[] audio = storageService.read(audioPath);
            if (!isWave(audio)) {
                throw new BizException(ResultCode.BAD_REQUEST, "音频不是有效的 WAV 文件，请重新上传或等待转码完成后重试");
            }
            AsrTranscriptVO transcript = asrClient.transcribe(audio, asrProperties.getLanguage());
            if (transcript == null) {
                throw new BizException(ResultCode.INTERNAL_ERROR, "语音识别服务未返回结果");
            }
            // 转写可能持续数十秒；保存前再次确认任务仍对应当前音频。
            ensureCurrentAudio(task);
            task.setTranscriptText(transcript.text());
            task.setAudioSeconds(transcript.audioSeconds());
            task.setInferenceSeconds(transcript.inferenceSeconds());
            task.setLanguage(
                    StringUtils.hasText(transcript.language())
                            ? transcript.language()
                            : asrProperties.getLanguage());
            if (asrTaskMapper.saveTranscript(
                            task.getId(),
                            task.getTranscriptText(),
                            task.getAudioSeconds(),
                            task.getInferenceSeconds(),
                            task.getLanguage())
                    == 0) {
                throw new BizException(ResultCode.CONFLICT, "ASR 任务状态已变化，停止写入识别结果");
            }
        }

        ensureCurrentAudio(task);
        // 上下文会按 trialId + 当前原始 audioPath 绑定刚保存的文本，再统一重算报告。
        trialService.reEvaluateInternal(task.getTrialId());
    }

    private void ensureCurrentAudio(AsrTask task) {
        Trial trial = trialMapper.selectById(task.getTrialId());
        if (trial == null) {
            throw new BizException(ResultCode.NOT_FOUND, "试讲记录不存在");
        }
        if (!Objects.equals(trial.getAudioPath(), task.getAudioPath())) {
            throw new BizException(ResultCode.CONFLICT, "试讲音频已替换，旧音频识别任务已终止");
        }
    }

    /** 原始文件是 WAV 时直接使用；其他格式等待上传链路生成的同名 WAV。 */
    private String awaitWaveAudio(String originalPath) {
        if (!MediaTranscodePaths.needsTranscode(
                com.example.common.storage.MediaKind.AUDIO, originalPath)) {
            return originalPath;
        }
        String derivedPath =
                MediaTranscodePaths.derivedPath(
                        com.example.common.storage.MediaKind.AUDIO, originalPath);
        long timeoutMillis = Math.max(0, asrProperties.getAudioReadyTimeout().toMillis());
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
        while (true) {
            if (storageService.exists(derivedPath)) {
                return derivedPath;
            }
            long remainingNanos = deadline - System.nanoTime();
            if (remainingNanos <= 0) {
                throw new BizException(
                        ResultCode.BUSINESS_ERROR,
                        "等待音频转码超时（" + timeoutMillis / 1000 + " 秒），请稍后重试");
            }
            try {
                Thread.sleep(
                        Math.min(
                                TRANSCODE_POLL_MILLIS,
                                Math.max(1, TimeUnit.NANOSECONDS.toMillis(remainingNanos))));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new BizException(ResultCode.INTERNAL_ERROR, "等待音频转码时被中断");
            }
        }
    }

    private static String errorMessage(Exception e) {
        String message =
                StringUtils.hasText(e.getMessage()) ? e.getMessage() : e.getClass().getSimpleName();
        return message.length() <= 1000 ? message : message.substring(0, 1000);
    }

    private static boolean isWave(byte[] bytes) {
        return bytes != null
                && bytes.length >= 12
                && bytes[0] == 'R'
                && bytes[1] == 'I'
                && bytes[2] == 'F'
                && bytes[3] == 'F'
                && bytes[8] == 'W'
                && bytes[9] == 'A'
                && bytes[10] == 'V'
                && bytes[11] == 'E';
    }
}
