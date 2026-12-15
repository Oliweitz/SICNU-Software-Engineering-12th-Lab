package com.example.module.trial.dto;

import com.example.module.evaluate.DimensionScore;
import com.example.module.evaluate.IssueItem;
import com.fasterxml.jackson.databind.JsonNode;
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

    /** 未进行语音识别时的原因说明（如音频非 WAV、ASR 服务不可用等） */
    private String asrNote;

    /** 逐句建议（来自 media_analysis_json.sentenceFeedback，未做语音识别时为 null） */
    private JsonNode sentenceFeedback;

    /** 音量客观分析摘要（来自 media_analysis_json.volume，未上传音频或格式不支持时为 null） */
    private JsonNode volume;

    /** 课堂讲解实时评测摘要（实时语音 + 姿态，来自 media_analysis_json.liveEvaluation） */
    private JsonNode liveEvaluation;

    /** 虚拟课堂行为统计摘要（来自 media_analysis_json.classroomBehavior） */
    private JsonNode classroomBehavior;
}
