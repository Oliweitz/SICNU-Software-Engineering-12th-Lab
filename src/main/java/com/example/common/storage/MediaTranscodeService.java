package com.example.common.storage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * 上传后转码服务（FFmpeg）
 *
 * <p>解决两个跨端问题：
 *
 * <ol>
 *   <li><b>跨浏览器回放</b>：浏览器录制产物是 WebM（Safari 不支持录制，部分版本也不能播放），统一转 H.264/AAC MP4 后全平台可播；
 *   <li><b>ASR 输入格式</b>：本地 SenseVoice 与音量分析只接受 16kHz 单声道 PCM WAV，mp3/m4a 等格式统一转 WAV 后才能参与普通话与音量评测。
 * </ol>
 *
 * <p><b>降级策略</b>：未安装 FFmpeg、转码超时或失败时只记录日志并跳过，原始文件照常上传与回放（WebM 在 Chrome
 * 可用）；转码产物与原始文件同目录同名、仅扩展名不同，业务侧通过 {@link #preferDerivedAudio} / {@link #preferPlayableVideo}
 * 旁路探测，无需数据库字段。
 */
@Slf4j
@Service
public class MediaTranscodeService {

    /** 探测 FFmpeg 是否可用的超时（秒） */
    private static final int PROBE_TIMEOUT_SECONDS = 5;

    private final StorageService storageService;

    private final StorageProperties properties;

    private final Executor executor;

    /** FFmpeg 可用性缓存：探测一次后复用，避免每次上传都启动子进程 */
    private volatile Boolean ffmpegAvailable;

    public MediaTranscodeService(
            StorageService storageService,
            StorageProperties properties,
            @Qualifier("mediaTranscodeExecutor") Executor executor) {
        this.storageService = storageService;
        this.properties = properties;
        this.executor = executor;
    }

    /** 上传成功后异步转码；条件不满足时直接跳过，不阻塞上传响应 */
    public void transcodeAsync(String relativePath, MediaKind kind) {
        if (!properties.getTranscode().isEnabled()
                || !MediaTranscodePaths.needsTranscode(kind, relativePath)) {
            return;
        }
        if (!isFfmpegAvailable()) {
            log.warn(
                    "未找到可用的 FFmpeg（{}），跳过转码，原始文件仍可回放：{}",
                    properties.getTranscode().getFfmpegPath(),
                    relativePath);
            return;
        }
        String derivedPath = MediaTranscodePaths.derivedPath(kind, relativePath);
        try {
            executor.execute(() -> transcode(relativePath, derivedPath, kind));
        } catch (RejectedExecutionException e) {
            log.warn("转码队列已满，跳过本次转码：{}", relativePath);
        }
    }

    /** 评测用音频：优先使用转码后的 WAV，未就绪时回退原始文件 */
    public String preferDerivedAudio(String audioPath) {
        return preferDerived(audioPath, MediaKind.AUDIO);
    }

    /** 回放用视频：优先使用转码后的 MP4（全平台可播），未就绪时回退原始文件 */
    public String preferPlayableVideo(String videoPath) {
        return preferDerived(videoPath, MediaKind.VIDEO);
    }

    /** 探测 FFmpeg 是否可用（结果缓存） */
    public boolean isFfmpegAvailable() {
        Boolean cached = ffmpegAvailable;
        if (cached != null) {
            return cached;
        }
        synchronized (this) {
            if (ffmpegAvailable == null) {
                ffmpegAvailable = probe();
            }
            return ffmpegAvailable;
        }
    }

    private String preferDerived(String relativePath, MediaKind kind) {
        if (!StringUtils.hasText(relativePath)
                || !MediaTranscodePaths.needsTranscode(kind, relativePath)) {
            return relativePath;
        }
        String derivedPath = MediaTranscodePaths.derivedPath(kind, relativePath);
        try {
            return storageService.exists(derivedPath) ? derivedPath : relativePath;
        } catch (RuntimeException e) {
            return relativePath;
        }
    }

    private void transcode(String source, String target, MediaKind kind) {
        try {
            if (storageService.exists(target)) {
                return;
            }
            Path input = storageService.locate(source);
            Path output =
                    Files.createTempFile(
                            "transcode-", "." + MediaTranscodePaths.targetExtension(kind));
            try {
                if (!runFfmpeg(kind, input, output)) {
                    return;
                }
                storageService.saveFile(target, output);
                log.info("转码完成：{} -> {}", source, target);
            } finally {
                deleteQuietly(output);
            }
        } catch (RuntimeException | IOException e) {
            // 转码失败不影响原始文件与上传结果
            log.warn("转码失败，保留原始文件：path={}, reason={}", source, e.getMessage());
        }
    }

    private boolean runFfmpeg(MediaKind kind, Path input, Path output) throws IOException {
        List<String> command = new ArrayList<>();
        command.add(properties.getTranscode().getFfmpegPath());
        command.add("-y");
        command.add("-hide_banner");
        command.add("-loglevel");
        command.add("error");
        command.add("-i");
        command.add(input.toString());
        if (kind == MediaKind.AUDIO) {
            // 16kHz 单声道 PCM：本地 ASR 与音量分析唯一接受的格式
            command.addAll(List.of("-vn", "-ac", "1", "-ar", "16000", "-c:a", "pcm_s16le"));
        } else {
            // H.264 + AAC，并前置 moov，浏览器可边下边播
            command.addAll(
                    List.of(
                            "-c:v", "libx264",
                            "-preset", properties.getTranscode().getPreset(),
                            "-crf", properties.getTranscode().getVideoCrf(),
                            "-c:a", "aac",
                            "-b:a", "128k",
                            "-movflags", "+faststart"));
        }
        command.add(output.toString());

        Process process =
                new ProcessBuilder(command)
                        .redirectErrorStream(true)
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                        .start();
        try {
            boolean finished =
                    process.waitFor(
                            properties.getTranscode().getTimeoutSeconds(), TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                log.warn("转码超时（{} 秒）：{}", properties.getTranscode().getTimeoutSeconds(), input);
                return false;
            }
            if (process.exitValue() != 0) {
                log.warn("转码失败，FFmpeg 退出码 {}：{}", process.exitValue(), input);
                return false;
            }
            return Files.isRegularFile(output) && Files.size(output) > 0;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private boolean probe() {
        try {
            Process process =
                    new ProcessBuilder(properties.getTranscode().getFfmpegPath(), "-version")
                            .redirectErrorStream(true)
                            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                            .start();
            boolean finished = process.waitFor(PROBE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                return false;
            }
            return process.exitValue() == 0;
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static void deleteQuietly(Path path) {
        if (path == null) {
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // 临时文件清理失败不影响业务
        }
    }
}
