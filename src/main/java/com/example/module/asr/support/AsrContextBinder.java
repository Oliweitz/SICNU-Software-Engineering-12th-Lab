package com.example.module.asr.support;

import com.example.module.asr.entity.AsrTask;
import com.example.module.asr.mapper.AsrTaskMapper;
import com.example.module.evaluate.TrialContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** 把当前音频的最近一次 ASR 任务结果绑定到评测上下文。 */
@Component
@Slf4j
@RequiredArgsConstructor
public class AsrContextBinder {

    /*
     * 代码导读（异步 ASR 结果绑定）：
     * - 评测上下文构建时，按 trialId + 当前 audioPath 查最近一次 ASR 任务；
     * - 只有音频未更换时才绑定转写，避免旧音频的识别结果混入新报告；
     * - 转写文本、耗时、语言、任务状态和错误会进入 TrialContext，供 AsrEvaluator 生成普通话分或 asrNote；
     * - 老库缺表/缺列时捕获 DataAccessException，降级为不绑定 ASR，不阻塞规则评测。
     */
    private final AsrTaskMapper asrTaskMapper;

    /** 必须同时使用 trialId 与原始 audioPath 查询：音频替换后，旧任务文本不得混入新一次评测。 转写完成但报告刷新失败的任务也会绑定，重试时可以直接复用文本。 */
    public void bind(TrialContext.TrialContextBuilder builder, Long trialId, String audioPath) {
        if (trialId == null || !StringUtils.hasText(audioPath)) {
            return;
        }
        AsrTask task;
        try {
            task = asrTaskMapper.findByTrialAndAudio(trialId, audioPath);
        } catch (DataAccessException e) {
            // 老库未执行 V22 时仍允许规则 / 板书 / 姿态重评测，部署迁移后自动恢复 ASR 状态绑定。
            log.warn("读取 ASR 任务失败，本次不绑定转写：trialId={}, reason={}", trialId, e.getMessage());
            return;
        }
        if (task == null) {
            return;
        }
        builder.asrTranscript(task.getTranscriptText())
                .asrAudioSeconds(task.getAudioSeconds())
                .asrInferenceSeconds(task.getInferenceSeconds())
                .asrLanguage(task.getLanguage())
                .asrTaskStatus(task.getStatus())
                .asrError(task.getErrorMessage());
    }
}
