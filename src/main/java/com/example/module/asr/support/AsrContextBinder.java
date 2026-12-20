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
