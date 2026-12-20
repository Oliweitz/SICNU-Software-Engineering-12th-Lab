package com.example.module.trial.dto;

import com.example.module.evaluate.DimensionScore;
import com.example.module.evaluate.IssueItem;
import com.example.module.evaluate.SentenceFeedback;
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

    /** 板书截图地址（相对前端 baseURL，未上传时为 null） */
    private String boardUrl;

    /** 逐句建议（含示范话术，前端可用浏览器语音合成朗读） */
    private List<SentenceFeedback> sentenceFeedbacks;

    /** 板书截图客观指标（清晰度 / 墨迹占比 / 行整齐度），未上传时为 null */
    private JsonNode boardAnalysis;

    /** 语音识别文本（未上传音频或 ASR 不可用时为 null） */
    private String asrTranscript;

    /** 语音识别字错率（0~1，未识别时为 null） */
    private Double asrCer;

    /** 未进行语音识别时的原因说明（如音频非 WAV、ASR 服务不可用等） */
    private String asrNote;

    /** 音量客观分析摘要（来自 media_analysis_json.volume，未上传音频或格式不支持时为 null） */
    private JsonNode volume;

    /** 教姿教态客观分析摘要（来自 media_analysis_json.posture，未做视频姿态分析时为 null） */
    private JsonNode posture;

    /** 课堂讲解实时评测摘要（实时语音 + 姿态，来自 media_analysis_json.liveEvaluation） */
    private JsonNode liveEvaluation;

    /** 虚拟课堂行为统计摘要（来自 media_analysis_json.classroomBehavior） */
    private JsonNode classroomBehavior;
}
