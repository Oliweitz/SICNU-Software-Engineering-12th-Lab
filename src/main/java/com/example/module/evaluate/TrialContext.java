package com.example.module.evaluate;

import java.util.List;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 试讲评测输入上下文（见 docs/技术方案.md 第 6.2 节）
 *
 * <p>由 trial 模块在触发评测时组装：试讲稿 + 任务评分标准 + 各环节实测时长 + 音视频路径（迭代 4/5 供 {@code AsrEvaluator} / {@code
 * PostureEvaluator} 使用）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TrialContext {

    /** 试讲任务 id */
    private Long taskId;

    /** 试讲稿全文（含 [环节]、[板书] 标记） */
    private String scriptText;

    /** 任务配置的知识点清单（教学内容维度覆盖度比对） */
    private List<String> knowledgePoints;

    /**
     * 各维度的评分权重（来自任务 {@code rubric_json}，教师可自定义）
     *
     * <p>由 {@code EvaluationEngine} 用于计算总分：总分 = Σ(维度分 × 维度权重) ÷ Σ(维度权重)。 为空时引擎回退到内置默认权重（内容 25 / 表达
     * 25 / 教态 15 / 互动 15 / 板书 10 / 时间 10）。
     */
    private Map<Dimension, Integer> dimensionWeights;

    /** 各环节实测时长（秒），key 为环节名：导入/新授/练习/小结/作业 */
    private Map<String, Integer> stageTimes;

    /** 试讲总时长（秒） */
    private Integer durationSeconds;

    /** 试讲音频路径（可选，迭代 4 起） */
    private String audioPath;

    /** 试讲视频路径（可选，迭代 4 起） */
    private String videoPath;

    /** 板书截图路径（可选，板书字迹整洁度分析用） */
    private String boardImagePath;

    /**
     * 板书截图客观指标（可选）
     *
     * <p>由 trial 模块用 {@code BoardImageAnalyzer} 从板书截图计算后传入，包含 sharpness（清晰度）、inkRatio（墨迹占比）、
     * alignment（行整齐度偏差）与 score（整洁度综合分）。为空时 {@code BoardEvaluator} 不产出板书维度，引擎按剩余权重归一化。
     */
    private Map<String, Double> boardMetrics;

    /**
     * 试讲音频的语音识别文本（可选，迭代 4 起）
     *
     * <p>由 ASR 后台任务调用本地 sidecar 后持久化，再由 trial 模块按当前音频绑定并传入；为空时 {@code AsrEvaluator}
     * 返回空结果，教学表达维度自动退回纯文本规则分。
     */
    private String asrTranscript;

    /** 当前音频最近一次 ASR 的音频时长（秒），由异步任务结果传入 */
    private Double asrAudioSeconds;

    /** 当前音频最近一次 ASR 的推理耗时（秒） */
    private Double asrInferenceSeconds;

    /** 当前音频最近一次 ASR 的识别语言 */
    private String asrLanguage;

    /** 当前音频最新任务状态：PENDING / RUNNING / SUCCEEDED / FAILED；无任务时为空 */
    private String asrTaskStatus;

    /** 当前音频最近一次 ASR 失败原因，用于报告页降级提示 */
    private String asrError;

    /**
     * 浏览器端视频姿态关键点帧（可选，来自 trial.pose_frames_json）
     *
     * <p>由前端用 MediaPipe Pose 在浏览器分析已上传试讲视频后上报；非空时 {@code PostureEvaluator}
     * 优先使用该帧序列做客观分析，无需部署外部关键点推理服务。
     */
    private List<com.example.module.evaluate.support.PoseFrame> poseFrames;

    /**
     * 自评量表结果（10 项自评，来自 trial.self_assessment_json）
     *
     * <p>用途：普通话 / 教姿教态维度的**保底数据来源**——ASR 服务不可用、未上传音视频或识别失败时，{@code AsrEvaluator} / {@code
     * PostureEvaluator} 回退为「自评量表 + 教师评分」（见技术方案第 6.4 节）。
     */
    private Map<String, Integer> selfAssessment;
}
