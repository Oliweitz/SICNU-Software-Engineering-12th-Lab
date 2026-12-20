package com.example.module.asr.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 试讲语音识别异步任务（asr_task 表，V22）。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("asr_task")
public class AsrTask {

    public static final String PENDING = "PENDING";
    public static final String RUNNING = "RUNNING";
    public static final String SUCCEEDED = "SUCCEEDED";
    public static final String FAILED = "FAILED";

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long trialId;

    private Long userId;

    /** 任务绑定的原始音频路径，不使用可能随后才生成的转码路径。 */
    private String audioPath;

    private String status;

    private String transcriptText;

    private Double audioSeconds;

    private Double inferenceSeconds;

    private String language;

    private String errorMessage;

    private Boolean reportRefreshed;

    private Integer attempts;

    private LocalDateTime createdAt;

    private LocalDateTime startedAt;

    private LocalDateTime finishedAt;

    private LocalDateTime updatedAt;
}
