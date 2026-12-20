package com.example.module.asr.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.module.asr.entity.AsrTask;
import java.util.List;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** ASR 任务 Mapper；状态迁移均带前置状态，避免并发执行互相覆盖。 */
public interface AsrTaskMapper extends BaseMapper<AsrTask> {

    @Select(
            "SELECT * FROM asr_task WHERE trial_id = #{trialId} AND audio_path = #{audioPath} "
                    + "ORDER BY id DESC LIMIT 1")
    AsrTask findByTrialAndAudio(
            @Param("trialId") Long trialId, @Param("audioPath") String audioPath);

    @Select("SELECT * FROM asr_task WHERE status IN ('PENDING', 'RUNNING') ORDER BY id")
    List<AsrTask> findRecoverable();

    @Update(
            "UPDATE asr_task SET status = 'RUNNING', attempts = attempts + 1, "
                    + "started_at = NOW(), finished_at = NULL, error_message = NULL, updated_at = NOW() "
                    + "WHERE id = #{id} AND status = 'PENDING'")
    int claim(@Param("id") Long id);

    @Update(
            "UPDATE asr_task SET status = 'PENDING', report_refreshed = 0, started_at = NULL, finished_at = NULL, "
                    + "error_message = NULL, updated_at = NOW() "
                    + "WHERE id = #{id} AND status = 'FAILED'")
    int retry(@Param("id") Long id);

    @Update(
            "UPDATE asr_task SET status = 'PENDING', started_at = NULL, finished_at = NULL, "
                    + "error_message = NULL, updated_at = NOW() "
                    + "WHERE id = #{id} AND status = 'RUNNING'")
    int resetForRecovery(@Param("id") Long id);

    @Update(
            "UPDATE asr_task SET transcript_text = #{transcriptText}, audio_seconds = #{audioSeconds}, "
                    + "inference_seconds = #{inferenceSeconds}, language = #{language}, updated_at = NOW() "
                    + "WHERE id = #{id} AND status = 'RUNNING'")
    int saveTranscript(
            @Param("id") Long id,
            @Param("transcriptText") String transcriptText,
            @Param("audioSeconds") Double audioSeconds,
            @Param("inferenceSeconds") Double inferenceSeconds,
            @Param("language") String language);

    @Update(
            "UPDATE asr_task SET status = 'SUCCEEDED', report_refreshed = 1, error_message = NULL, "
                    + "finished_at = NOW(), updated_at = NOW() WHERE id = #{id} AND status = 'RUNNING'")
    int markSucceeded(@Param("id") Long id);

    @Update(
            "UPDATE asr_task SET status = 'FAILED', report_refreshed = 0, error_message = #{errorMessage}, "
                    + "finished_at = NOW(), updated_at = NOW() "
                    + "WHERE id = #{id} AND status IN ('PENDING', 'RUNNING')")
    int markFailed(@Param("id") Long id, @Param("errorMessage") String errorMessage);
}
