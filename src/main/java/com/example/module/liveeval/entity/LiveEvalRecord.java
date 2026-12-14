package com.example.module.liveeval.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;

/** 课堂讲解实时评测记录（live_eval_record 表，见 V17 迁移） */
@Data
@TableName("live_eval_record")
public class LiveEvalRecord {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private Long trialId;

    private String scriptText;

    private String transcript;

    private Integer speechScore;

    private BigDecimal postureScore;

    private BigDecimal totalScore;

    private BigDecimal cer;

    private BigDecimal charsPerMinute;

    private Integer charCount;

    private BigDecimal audioSeconds;

    private Integer fillerCount;

    private String issuesJson;

    private String postureJson;

    private LocalDateTime finishedAt;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
