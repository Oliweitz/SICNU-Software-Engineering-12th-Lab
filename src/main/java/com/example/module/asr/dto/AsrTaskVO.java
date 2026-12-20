package com.example.module.asr.dto;

import com.example.module.asr.entity.AsrTask;
import java.time.LocalDateTime;

/** ASR 异步任务状态；音频路径属于服务端内部信息，不下发给前端。 */
public record AsrTaskVO(
        Long id,
        Long trialId,
        String status,
        String transcriptText,
        Double audioSeconds,
        Double inferenceSeconds,
        String language,
        String errorMessage,
        Boolean reportRefreshed,
        Integer attempts,
        LocalDateTime createdAt,
        LocalDateTime startedAt,
        LocalDateTime finishedAt) {

    public static AsrTaskVO from(AsrTask task) {
        if (task == null) {
            return null;
        }
        return new AsrTaskVO(
                task.getId(),
                task.getTrialId(),
                task.getStatus(),
                task.getTranscriptText(),
                task.getAudioSeconds(),
                task.getInferenceSeconds(),
                task.getLanguage(),
                task.getErrorMessage(),
                task.getReportRefreshed(),
                task.getAttempts(),
                task.getCreatedAt(),
                task.getStartedAt(),
                task.getFinishedAt());
    }
}
