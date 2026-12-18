package com.example.module.review.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 教师批阅视图 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReviewVO {

    private Long id;
    private Long trialId;
    private Long taskId;
    private String taskTitle;
    private Long studentId;
    private String studentName;
    private Long teacherId;
    private String teacherName;
    private BigDecimal score;
    private String comment;

    /** 板书字迹评分（0~100，教师未单独评分时为 null；技术方案 §2.5 4.5） */
    private BigDecimal boardScore;

    /** 板书字迹评语（未填写时为 null） */
    private String boardComment;

    /** 是否附有语音点评 */
    private Boolean hasAudio;

    /**
     * 语音点评播放地址（相对路径，需要 Authorization 头）
     *
     * <p>前端需用 axios 以 blob 方式取回后再播放，不能直接塞进 {@code <audio src>}。
     */
    private String audioUrl;

    private LocalDateTime createdAt;
}
