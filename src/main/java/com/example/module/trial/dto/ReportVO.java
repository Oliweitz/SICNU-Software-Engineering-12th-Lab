package com.example.module.trial.dto;

import com.example.module.evaluate.DimensionScore;
import com.example.module.evaluate.IssueItem;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 评测报告视图（前后端契约见 docs/技术方案.md §6.3） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReportVO {

    private Long id;
    private Long trialId;
    private Long taskId;
    private String taskTitle;
    private Long studentId;
    private String studentName;
    private BigDecimal totalScore;
    private List<DimensionScore> dimensions;
    private List<IssueItem> issues;
    private String evaluatorType;
    private LocalDateTime createdAt;

    /** 试讲音频回放地址（相对前端 baseURL，未上传时为 null） */
    private String audioUrl;

    /** 试讲视频回放地址（相对前端 baseURL，未上传时为 null） */
    private String videoUrl;

    /** 语音识别文本（未上传音频或 ASR 不可用时为 null） */
    private String asrTranscript;

    /** 语音识别字错率（0~1，未识别时为 null） */
    private Double asrCer;
}
