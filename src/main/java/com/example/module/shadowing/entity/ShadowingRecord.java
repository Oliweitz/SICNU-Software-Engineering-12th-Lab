package com.example.module.shadowing.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;

/** 跟读训练记录实体（shadowing_record 表，见 docs/init.sql 第 5.3 节） */
@Data
@TableName("shadowing_record")
public class ShadowingRecord {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private String referenceText;

    private String transcript;

    private BigDecimal cer;

    private BigDecimal pronunciationScore;

    private BigDecimal volumeScore;

    private BigDecimal intonationScore;

    private BigDecimal fluencyScore;

    private BigDecimal totalScore;

    private Integer charCount;

    private BigDecimal charsPerMinute;

    private BigDecimal audioSeconds;

    /** 反馈明细 JSON（逐句对比 / 音量指标 / 语调指标 / 问题与建议） */
    private String feedbackJson;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
