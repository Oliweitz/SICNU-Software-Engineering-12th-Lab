package com.example.module.liveeval.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.common.PageResult;
import com.example.module.evaluate.Dimension;
import com.example.module.evaluate.DimensionScore;
import com.example.module.evaluate.IssueItem;
import com.example.module.evaluate.IssueLevel;
import com.example.module.liveeval.dto.LiveEvalRecordVO;
import com.example.module.liveeval.dto.LivePostureVO;
import com.example.module.liveeval.dto.LiveReportVO;
import com.example.module.liveeval.entity.LiveEvalRecord;
import com.example.module.liveeval.mapper.LiveEvalRecordMapper;
import com.example.module.task.entity.Task;
import com.example.module.task.mapper.TaskMapper;
import com.example.module.trial.entity.EvaluationReport;
import com.example.module.trial.entity.Trial;
import com.example.module.trial.mapper.EvaluationReportMapper;
import com.example.module.trial.mapper.TrialMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * 实时评测持久化：保存 live_eval_record 历史，并在关联试讲时写回正式评测报告
 *
 * <p>写回规则：语音表达分按「已有表达分 × 60% + 实时语音分 × 40%」融合；姿态分直接替换为实时教姿教态分； 然后按报告中的维度权重重新计算总分；实时问题建议与原始指标写入
 * issues_json / media_analysis_json.liveEvaluation。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LiveEvalPersistenceService {

    private static final DateTimeFormatter DATE_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final Map<String, Integer> DEFAULT_WEIGHTS =
            Map.of(
                    "content", 25,
                    "expression", 25,
                    "posture", 15,
                    "interaction", 15,
                    "board", 10,
                    "time", 10);

    private final LiveEvalRecordMapper recordMapper;

    private final EvaluationReportMapper reportMapper;

    private final TrialMapper trialMapper;

    private final TaskMapper taskMapper;

    private final ObjectMapper objectMapper;

    /** 保存评测历史并按需写回试讲报告；写回失败只记日志，不影响实时评测返回 */
    public void saveAndAttach(Long userId, Long trialId, String scriptText, LiveReportVO report) {
        LocalDateTime finishedAt = LocalDateTime.now();
        Long recordId = saveRecord(userId, trialId, scriptText, report, finishedAt);
        if (trialId != null) {
            try {
                attachToReport(trialId, report);
            } catch (Exception e) {
                log.warn(
                        "实时评测写回试讲报告失败: trialId={}, recordId={}, error={}",
                        trialId,
                        recordId,
                        e.getMessage());
            }
        }
    }

    private Long saveRecord(
            Long userId,
            Long trialId,
            String scriptText,
            LiveReportVO report,
            LocalDateTime finishedAt) {
        LiveEvalRecord record = new LiveEvalRecord();
        record.setUserId(userId);
        record.setTrialId(trialId);
        record.setScriptText(scriptText);
        record.setTranscript(report.getTranscript());
        record.setSpeechScore(report.getSpeechScore());
        record.setPostureScore(toDecimal(report.getPostureScore(), 1));
        record.setTotalScore(toDecimal(report.getTotalScore(), 1));
        record.setCer(toDecimal(report.getCer(), 4));
        record.setCharsPerMinute(
                BigDecimal.valueOf(report.getCharsPerMinute())
                        .setScale(1, java.math.RoundingMode.HALF_UP));
        record.setCharCount(report.getCharCount());
        record.setAudioSeconds(
                BigDecimal.valueOf(report.getAudioSeconds())
                        .setScale(2, java.math.RoundingMode.HALF_UP));
        record.setFillerCount(report.getFillerCount());
        record.setIssuesJson(toJson(report.getIssues() == null ? List.of() : report.getIssues()));
        record.setPostureJson(toJson(report.getPosture()));
        record.setFinishedAt(finishedAt);
        recordMapper.insert(record);
        return record.getId();
    }

    /** 把实时评测结果写入正式试讲报告的维度分、问题建议和 media_analysis_json.liveEvaluation */
    private void attachToReport(Long trialId, LiveReportVO live) {
        Trial trial = trialMapper.selectById(trialId);
        if (trial == null) {
            return;
        }
        EvaluationReport report =
                reportMapper.selectOne(
                        Wrappers.<EvaluationReport>lambdaQuery()
                                .eq(EvaluationReport::getTrialId, trialId));
        if (report == null) {
            return;
        }
        List<DimensionScore> dimensions = parseDimensions(report.getDimensionScoresJson());
        Map<String, Integer> rubricWeights = rubricWeights(trial.getTaskId());
        List<IssueItem> issues = parseIssues(report.getIssuesJson());
        Set<String> issueKeys = new HashSet<>();
        for (IssueItem issue : issues) {
            issueKeys.add(issue.getTitle() + "|" + issue.getDetail());
        }

        boolean liveApplied = false;
        if (live.getSpeechScore() != null) {
            liveApplied = true;
            DimensionScore expression = findDimension(dimensions, Dimension.EXPRESSION.getKey());
            if (expression == null) {
                expression =
                        new DimensionScore(
                                Dimension.EXPRESSION.getKey(),
                                Dimension.EXPRESSION.getName(),
                                live.getSpeechScore(),
                                rubricWeights.getOrDefault(
                                        Dimension.EXPRESSION.getKey(),
                                        DEFAULT_WEIGHTS.get(Dimension.EXPRESSION.getKey())));
                dimensions.add(expression);
            } else {
                expression.setScore(
                        round1(expression.getScore() * 0.6 + live.getSpeechScore() * 0.4));
            }
        }
        LivePostureVO posture = live.getPosture();
        if (posture != null && posture.isEvaluated() && posture.getScore() != null) {
            liveApplied = true;
            DimensionScore postureDim = findDimension(dimensions, Dimension.POSTURE.getKey());
            if (postureDim == null) {
                postureDim =
                        new DimensionScore(
                                Dimension.POSTURE.getKey(),
                                Dimension.POSTURE.getName(),
                                posture.getScore(),
                                rubricWeights.getOrDefault(
                                        Dimension.POSTURE.getKey(),
                                        DEFAULT_WEIGHTS.get(Dimension.POSTURE.getKey())));
                dimensions.add(postureDim);
            } else {
                postureDim.setScore(round1(posture.getScore()));
            }
        }
        if (!liveApplied) {
            // 只有历史记录、没有可用于报告的数据：也把原始记录写入 media_analysis_json 便于展示
        }
        double total = 0;
        int weightTotal = 0;
        for (DimensionScore dimension : dimensions) {
            if (dimension.getWeight() > 0) {
                total += dimension.getScore() * dimension.getWeight();
                weightTotal += dimension.getWeight();
            }
        }
        report.setTotalScore(
                BigDecimal.valueOf(round1(weightTotal == 0 ? 0 : total / weightTotal))
                        .setScale(1, java.math.RoundingMode.HALF_UP));
        report.setDimensionScoresJson(toJson(dimensions));

        List<String> liveIssues = live.getIssues() == null ? List.of() : live.getIssues();
        for (String text : liveIssues) {
            if (!StringUtils.hasText(text)) {
                continue;
            }
            boolean postureIssue =
                    posture != null
                            && posture.getFindings() != null
                            && posture.getFindings().contains(text);
            String dimensionKey =
                    postureIssue ? Dimension.POSTURE.getKey() : Dimension.EXPRESSION.getKey();
            String title = issueTitle(text);
            String detail = text;
            if (!issueKeys.add(title + "|" + detail)) {
                continue;
            }
            if (isIssueAlreadyCovered(issues, dimensionKey, text)) {
                continue;
            }
            issues.add(
                    IssueItem.builder()
                            .dimension(dimensionKey)
                            .level(IssueLevel.WARN)
                            .title(title)
                            .detail(detail)
                            .suggestion("根据实时讲解评测反馈针对性练习，并在后续试讲中复测。")
                            .build());
        }
        report.setIssuesJson(toJson(issues));

        JsonNode analysis = readAnalysis(report.getMediaAnalysisJson());
        if (analysis instanceof ObjectNode objectNode) {
            objectNode.set("liveEvaluation", objectMapper.valueToTree(live));
            report.setMediaAnalysisJson(toJson(objectNode));
        }
        if (liveApplied) {
            report.setEvaluatorType("HYBRID");
        }
        reportMapper.updateById(report);
        log.info(
                "实时评测已写回试讲报告: trialId={}, speech={}, posture={}, total={}",
                trialId,
                live.getSpeechScore(),
                posture == null ? null : posture.getScore(),
                report.getTotalScore());
    }

    private boolean isIssueAlreadyCovered(
            List<IssueItem> issues, String dimensionKey, String text) {
        for (IssueItem issue : issues) {
            if (dimensionKey.equals(issue.getDimension())
                    && issue.getDetail() != null
                    && (issue.getDetail().contains(text) || text.contains(issue.getDetail()))) {
                return true;
            }
        }
        return false;
    }

    private String issueTitle(String text) {
        if (text.contains("口头禅")) {
            return "口头禅偏多";
        }
        if (text.contains("语速")) {
            return "语速需要调整";
        }
        if (text.contains("普通话") || text.contains("字音")) {
            return "普通话字音偏差偏多";
        }
        if (text.contains("躯干")
                || text.contains("站")
                || text.contains("走动")
                || text.contains("手势")
                || text.contains("侧向")
                || text.contains("扭头")
                || text.contains("教姿")) {
            return "教姿教态可改进";
        }
        return "实时讲解评测建议";
    }

    private DimensionScore findDimension(List<DimensionScore> dimensions, String key) {
        for (DimensionScore dimension : dimensions) {
            if (key.equals(dimension.getKey())) {
                return dimension;
            }
        }
        return null;
    }

    private Map<String, Integer> rubricWeights(Long taskId) {
        Map<String, Integer> weights = new HashMap<>();
        if (taskId == null) {
            return weights;
        }
        Task task = taskMapper.selectById(taskId);
        if (task == null || !StringUtils.hasText(task.getRubricJson())) {
            return weights;
        }
        try {
            JsonNode dimensions = objectMapper.readTree(task.getRubricJson()).path("dimensions");
            if (dimensions.isArray()) {
                for (JsonNode item : dimensions) {
                    String key = item.path("key").asText(null);
                    int weight = item.path("weight").asInt(0);
                    if (StringUtils.hasText(key) && weight > 0) {
                        weights.put(key, weight);
                    }
                }
            }
        } catch (Exception e) {
            log.debug("解析任务评分权重失败: taskId={}", taskId);
        }
        return weights;
    }

    private List<DimensionScore> parseDimensions(String json) {
        if (!StringUtils.hasText(json)) {
            return new ArrayList<>();
        }
        try {
            List<DimensionScore> list =
                    objectMapper.readValue(json, new TypeReference<List<DimensionScore>>() {});
            return list == null ? new ArrayList<>() : new ArrayList<>(list);
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    private List<IssueItem> parseIssues(String json) {
        if (!StringUtils.hasText(json)) {
            return new ArrayList<>();
        }
        try {
            List<IssueItem> list =
                    objectMapper.readValue(json, new TypeReference<List<IssueItem>>() {});
            return list == null ? new ArrayList<>() : new ArrayList<>(list);
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    private JsonNode readAnalysis(String json) {
        if (!StringUtils.hasText(json)) {
            return objectMapper.createObjectNode();
        }
        try {
            JsonNode node = objectMapper.readTree(json);
            return node instanceof ObjectNode ? node : objectMapper.createObjectNode();
        } catch (Exception e) {
            return objectMapper.createObjectNode();
        }
    }

    /** 历史评测记录分页（当前用户自己的记录） */
    public PageResult<LiveEvalRecordVO> listRecords(Long userId, long pageNum, long pageSize) {
        long safePageNum = Math.max(1, pageNum);
        long safePageSize = Math.max(1, Math.min(pageSize, 100));
        LambdaQueryWrapper<LiveEvalRecord> wrapper = Wrappers.lambdaQuery();
        wrapper.eq(LiveEvalRecord::getUserId, userId)
                .orderByDesc(LiveEvalRecord::getFinishedAt)
                .orderByDesc(LiveEvalRecord::getId);
        Page<LiveEvalRecord> page =
                recordMapper.selectPage(new Page<>(safePageNum, safePageSize), wrapper);
        List<LiveEvalRecordVO> records = page.getRecords().stream().map(this::toVO).toList();
        return new PageResult<>(page.getTotal(), records);
    }

    private LiveEvalRecordVO toVO(LiveEvalRecord record) {
        List<String> issues = List.of();
        if (StringUtils.hasText(record.getIssuesJson())) {
            try {
                issues =
                        objectMapper.readValue(
                                record.getIssuesJson(), new TypeReference<List<String>>() {});
            } catch (Exception e) {
                issues = List.of();
            }
        }
        LivePostureVO posture = null;
        if (StringUtils.hasText(record.getPostureJson())) {
            try {
                posture = objectMapper.readValue(record.getPostureJson(), LivePostureVO.class);
            } catch (Exception e) {
                posture = null;
            }
        }
        return LiveEvalRecordVO.builder()
                .id(record.getId())
                .trialId(record.getTrialId())
                .transcript(record.getTranscript())
                .speechScore(record.getSpeechScore())
                .postureScore(
                        record.getPostureScore() == null
                                ? null
                                : record.getPostureScore().doubleValue())
                .totalScore(
                        record.getTotalScore() == null
                                ? null
                                : record.getTotalScore().doubleValue())
                .cer(record.getCer() == null ? null : record.getCer().doubleValue())
                .charsPerMinute(
                        record.getCharsPerMinute() == null
                                ? 0
                                : record.getCharsPerMinute().doubleValue())
                .charCount(record.getCharCount())
                .audioSeconds(
                        record.getAudioSeconds() == null
                                ? 0
                                : record.getAudioSeconds().doubleValue())
                .fillerCount(record.getFillerCount())
                .issues(issues)
                .posture(posture)
                .finishedAt(
                        record.getFinishedAt() == null
                                ? null
                                : record.getFinishedAt().format(DATE_TIME))
                .build();
    }

    private BigDecimal toDecimal(Double value, int scale) {
        if (value == null) {
            return null;
        }
        return BigDecimal.valueOf(value).setScale(scale, java.math.RoundingMode.HALF_UP);
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return null;
        }
    }

    private static double round1(double value) {
        return Math.round(value * 10) / 10.0;
    }
}
