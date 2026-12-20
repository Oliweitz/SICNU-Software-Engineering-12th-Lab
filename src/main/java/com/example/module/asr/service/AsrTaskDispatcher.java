package com.example.module.asr.service;

import com.example.module.asr.mapper.AsrTaskMapper;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

/** 将持久化的 ASR 任务投递到独立线程池。 */
@Slf4j
@Component
public class AsrTaskDispatcher {

    private final AsrTaskMapper asrTaskMapper;

    private final AsrTaskRunner runner;

    private final Executor executor;

    public AsrTaskDispatcher(
            AsrTaskMapper asrTaskMapper,
            AsrTaskRunner runner,
            @Qualifier("asrExecutor") Executor executor) {
        this.asrTaskMapper = asrTaskMapper;
        this.runner = runner;
        this.executor = executor;
    }

    /** 队列满时明确落失败状态，不能用 CallerRunsPolicy 把慢转写塞回 Web 请求线程。 */
    public void dispatch(Long taskId) {
        try {
            executor.execute(() -> runner.run(taskId));
        } catch (RejectedExecutionException e) {
            String message = "语音识别任务队列已满，请稍后重试";
            asrTaskMapper.markFailed(taskId, message);
            log.warn("ASR 任务投递被拒绝：taskId={}", taskId);
        }
    }
}
