package com.example.module.trial.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.common.BizException;
import com.example.common.PageResult;
import com.example.common.ResultCode;
import com.example.common.enums.Role;
import com.example.module.asr.client.AsrClient;
import com.example.module.asr.config.AsrProperties;
import com.example.module.asr.dto.AsrTranscriptVO;
import com.example.module.cert.service.CertificateService;
import com.example.module.clazz.entity.Clazz;
import com.example.module.clazz.entity.ClazzGroupStudent;
import com.example.module.clazz.entity.ClazzStudent;
import com.example.module.clazz.mapper.ClazzGroupStudentMapper;
import com.example.module.clazz.mapper.ClazzMapper;
import com.example.module.clazz.mapper.ClazzStudentMapper;
import com.example.module.evaluate.Dimension;
import com.example.module.evaluate.DimensionScore;
import com.example.module.evaluate.EvaluationResult;
import com.example.module.evaluate.IssueItem;
import com.example.module.evaluate.TrialContext;
import com.example.module.evaluate.client.EvaluationClient;
import com.example.module.evaluate.impl.AsrEvaluator;
import com.example.module.review.entity.Review;
import com.example.module.review.mapper.ReviewMapper;
import com.example.module.task.entity.Task;
import com.example.module.task.mapper.TaskMapper;
import com.example.module.trial.dto.ReportVO;
import com.example.module.trial.dto.TrialDetailVO;
import com.example.module.trial.dto.TrialSubmitRequest;
import com.example.module.trial.dto.TrialVO;
import com.example.module.trial.entity.EvaluationReport;
import com.example.module.trial.entity.Trial;
import com.example.module.trial.mapper.EvaluationReportMapper;
import com.example.module.trial.mapper.TrialMapper;
import com.example.module.trial.service.MediaStorageService;
import com.example.module.trial.service.TrialService;
import com.example.module.user.entity.SysUser;
import com.example.module.user.mapper.UserMapper;
import com.example.security.LoginUser;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

/** 试讲提交与查询实现 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TrialServiceImpl implements TrialService {

    private static final String STATUS_PUBLISHED = "PUBLISHED";

    private static final String TRIAL_SUBMITTED = "SUBMITTED";

    private static final String TRIAL_EVALUATED = "EVALUATED";

    private final TrialMapper trialMapper;

    private final EvaluationReportMapper reportMapper;

    private final TaskMapper taskMapper;

    private final ClazzMapper clazzMapper;

    private final ClazzStudentMapper clazzStudentMapper;

    private final ClazzGroupStudentMapper clazzGroupStudentMapper;

    private final UserMapper userMapper;

    private final ReviewMapper reviewMapper;

    private final CertificateService certificateService;

    private final EvaluationClient evaluationClient;

    private final AsrClient asrClient;

    private final AsrProperties asrProperties;

    private final MediaStorageService mediaStorageService;

    private final ObjectMapper objectMapper;

    @Override
    @Transactional
    public ReportVO submit(TrialSubmitRequest request, LoginUser current) {
        Task task = findTask(request.getTaskId());
        if (!STATUS_PUBLISHED.equals(task.getStatus())) {
            throw new BizException(ResultCode.BUSINESS_ERROR, "任务已关闭，不能提交试讲");
        }
        if (task.getDeadline() != null && task.getDeadline().isBefore(LocalDateTime.now())) {
            throw new BizException(ResultCode.BUSINESS_ERROR, "任务已截止，不能提交试讲");
        }
        Long member =
                clazzStudentMapper.selectCount(
                        Wrappers.<ClazzStudent>lambdaQuery()
                                .eq(ClazzStudent::getClazzId, task.getClazzId())
                                .eq(ClazzStudent::getStudentId, current.getId()));
        if (member == 0) {
            throw new BizException(ResultCode.FORBIDDEN, "只有本班学生可以提交该任务");
        }
        if (task.getGroupId() != null) {
            // 小组任务：只有该组学生可以提交（与任务列表的可见性口径一致）
            Long inGroup =
                    clazzGroupStudentMapper.selectCount(
                            Wrappers.<ClazzGroupStudent>lambdaQuery()
                                    .eq(ClazzGroupStudent::getGroupId, task.getGroupId())
                                    .eq(ClazzGroupStudent::getStudentId, current.getId()));
            if (inGroup == 0) {
                throw new BizException(ResultCode.FORBIDDEN, "该任务只面向指定小组，你不在该小组中");
            }
        }
        Long exists =
                trialMapper.selectCount(
                        Wrappers.<Trial>lambdaQuery()
                                .eq(Trial::getTaskId, task.getId())
                                .eq(Trial::getStudentId, current.getId()));
        if (exists > 0) {
            throw new BizException(ResultCode.CONFLICT, "该任务已提交过试讲，不能重复提交");
        }

        Trial trial = new Trial();
        trial.setTaskId(task.getId());
        trial.setStudentId(current.getId());
        trial.setScriptText(request.getScriptText().trim());
        trial.setDurationActual(request.getDurationActual());
        trial.setStageTimesJson(toJson(request.getStageTimes()));
        trial.setSelfAssessmentJson(toJson(request.getSelfAssessment()));
        trial.setStatus(TRIAL_SUBMITTED);
        trialMapper.insert(trial);

        RubricData rubric = parseRubric(task.getRubricJson());
        Map<String, Integer> stageTimes = toIntMap(request.getStageTimes());
        Map<String, Integer> selfAssessment = toIntMap(request.getSelfAssessment());

        TrialContext context = buildContext(trial, task, rubric, stageTimes, selfAssessment);

        EvaluationResult result = evaluationClient.evaluate(context);
        if (!result.evaluated()) {
            // 未评测不能落报告，否则会被进步曲线 / 达标判定当作 0 分
            throw new BizException(ResultCode.BUSINESS_ERROR, "评测未完成：请补充试讲稿与环节时长");
        }

        EvaluationReport report = new EvaluationReport();
        report.setTrialId(trial.getId());
        report.setTotalScore(
                BigDecimal.valueOf(result.getTotalScore()).setScale(1, RoundingMode.HALF_UP));
        report.setDimensionScoresJson(toJson(result.getDimensions()));
        report.setIssuesJson(toJson(result.getIssues()));
        report.setSuggestionsJson(toJson(suggestions(result.getIssues())));
        report.setEvaluatorType(evaluatorTypeOf(result));
        report.setMediaAnalysisJson(
                mergeAnalysis(report.getMediaAnalysisJson(), result.getMediaAnalysis()));
        reportMapper.insert(report);

        trial.setStatus(TRIAL_EVALUATED);
        trialMapper.updateById(trial);

        try {
            certificateService.issueIfQualified(
                    trial.getId(), trial.getStudentId(), task.getId(), result.getDimensions());
        } catch (Exception e) {
            // 证书颁发失败不应回滚试讲与评测报告
            log.warn("证书自动颁发失败: trialId={}, studentId={}", trial.getId(), trial.getStudentId(), e);
        }

        SysUser student = userMapper.selectById(current.getId());
        return toReportVO(report, trial, task, student);
    }

    @Override
    public PageResult<TrialVO> page(
            Long taskId, String status, long pageNum, long pageSize, LoginUser current) {
        LambdaQueryWrapper<Trial> wrapper = Wrappers.lambdaQuery();
        if (taskId != null) {
            wrapper.eq(Trial::getTaskId, taskId);
        }
        if (StringUtils.hasText(status)) {
            wrapper.eq(Trial::getStatus, status.trim());
        }

        if (isAdmin(current)) {
            // 管理员：全部试讲
        } else if (isTeacher(current)) {
            List<Long> taskIds = visibleTaskIds(current.getId());
            if (taskIds.isEmpty()) {
                return new PageResult<>(0, List.of());
            }
            wrapper.in(Trial::getTaskId, taskIds);
        } else {
            wrapper.eq(Trial::getStudentId, current.getId());
        }
        wrapper.orderByDesc(Trial::getId);

        Page<Trial> page = trialMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        return new PageResult<>(page.getTotal(), enrich(page.getRecords()));
    }

    @Override
    public TrialDetailVO detail(Long id, LoginUser current) {
        Trial trial = findTrial(id);
        Task task = findTask(trial.getTaskId());
        ensureVisible(trial, task, current);

        SysUser student = userMapper.selectById(trial.getStudentId());
        List<TrialVO> views = enrich(List.of(trial));
        EvaluationReport report =
                reportMapper.selectOne(
                        Wrappers.<EvaluationReport>lambdaQuery()
                                .eq(EvaluationReport::getTrialId, trial.getId()));
        return TrialDetailVO.builder()
                .trial(views.get(0))
                .report(report == null ? null : toReportVO(report, trial, task, student))
                .build();
    }

    @Override
    @Transactional
    public ReportVO uploadMedia(Long trialId, String kind, MultipartFile file, LoginUser current) {
        Trial trial = findTrial(trialId);
        if (current == null || !Objects.equals(trial.getStudentId(), current.getId())) {
            throw new BizException(ResultCode.FORBIDDEN, "只能上传自己的试讲音视频");
        }
        String normalizedKind = normalizeKind(kind);
        Task task = findTask(trial.getTaskId());
        EvaluationReport report =
                reportMapper.selectOne(
                        Wrappers.<EvaluationReport>lambdaQuery()
                                .eq(EvaluationReport::getTrialId, trial.getId()));
        if (report == null) {
            throw new BizException(ResultCode.NOT_FOUND, "评测报告尚未生成，无法写入音视频分析");
        }

        MediaStorageService.StoredFile stored =
                mediaStorageService.store(file, trial.getId(), normalizedKind);
        if ("audio".equals(normalizedKind)) {
            trial.setAudioPath(stored.relativePath());
        } else {
            trial.setVideoPath(stored.relativePath());
        }
        trialMapper.updateById(trial);

        // 仅 WAV 音频可转写；ASR 不可用时静默回退，不影响文件保存与已有评测结果
        AsrTranscriptVO transcript =
                "audio".equals(normalizedKind) ? transcribeQuietly(file, stored) : null;
        String existingTranscript = existingAsrText(report.getMediaAnalysisJson());
        Double existingCer = existingAsrCer(report.getMediaAnalysisJson());
        String effectiveTranscript = transcript != null ? transcript.text() : existingTranscript;
        Double cer =
                transcript != null
                        ? AsrEvaluator.characterErrorRate(
                                AsrEvaluator.normalize(trial.getScriptText()),
                                AsrEvaluator.normalize(transcript.text()))
                        : existingCer;

        report.setMediaAnalysisJson(
                mergeMediaAnalysis(
                        report.getMediaAnalysisJson(),
                        stored,
                        transcript,
                        cer,
                        effectiveTranscript));

        // 重新评测：有转写文本时 AsrEvaluator 参与教学表达维度
        RubricData rubric = parseRubric(task.getRubricJson());
        Map<String, Integer> stageTimes = parseIntMapJson(trial.getStageTimesJson());
        Map<String, Integer> selfAssessment = parseIntMapJson(trial.getSelfAssessmentJson());
        TrialContext context = buildContext(trial, task, rubric, stageTimes, selfAssessment);
        context.setAsrTranscript(effectiveTranscript);

        EvaluationResult result = evaluationClient.evaluate(context);
        if (result.evaluated()) {
            report.setTotalScore(
                    BigDecimal.valueOf(result.getTotalScore()).setScale(1, RoundingMode.HALF_UP));
            report.setDimensionScoresJson(toJson(result.getDimensions()));
            report.setIssuesJson(toJson(result.getIssues()));
            report.setSuggestionsJson(toJson(suggestions(result.getIssues())));
            report.setEvaluatorType(evaluatorTypeOf(result));
            report.setMediaAnalysisJson(
                    mergeAnalysis(report.getMediaAnalysisJson(), result.getMediaAnalysis()));
        }
        reportMapper.updateById(report);

        try {
            certificateService.issueIfQualified(
                    trial.getId(),
                    trial.getStudentId(),
                    task.getId(),
                    parseDimensions(report.getDimensionScoresJson()));
        } catch (Exception e) {
            log.warn("证书重算失败: trialId={}, studentId={}", trial.getId(), trial.getStudentId(), e);
        }

        SysUser student = userMapper.selectById(trial.getStudentId());
        return toReportVO(report, trial, task, student);
    }

    @Override
    public MediaFile loadMedia(Long trialId, String kind, LoginUser current) {
        Trial trial = findTrial(trialId);
        Task task = findTask(trial.getTaskId());
        ensureVisible(trial, task, current);
        String normalizedKind = normalizeKind(kind);
        String relative =
                "audio".equals(normalizedKind) ? trial.getAudioPath() : trial.getVideoPath();
        if (!StringUtils.hasText(relative)) {
            throw new BizException(
                    ResultCode.NOT_FOUND, "audio".equals(normalizedKind) ? "未上传试讲音频" : "未上传试讲视频");
        }
        Path path = mediaStorageService.resolve(relative);
        if (!Files.exists(path)) {
            throw new BizException(ResultCode.NOT_FOUND, "音视频文件不存在");
        }
        String extension = MediaStorageService.extensionOf(relative);
        return new MediaFile(path, MediaStorageService.contentTypeOf(extension));
    }

    private String normalizeKind(String kind) {
        String value = kind == null ? "" : kind.trim().toLowerCase(java.util.Locale.ROOT);
        if (!"audio".equals(value) && !"video".equals(value)) {
            throw new BizException(ResultCode.BAD_REQUEST, "kind 只能是 audio 或 video");
        }
        return value;
    }

    /** 音频转写；非 WAV、ASR 未启用或调用失败时返回 null，由调用方回退到纯文本评测 */
    private AsrTranscriptVO transcribeQuietly(
            MultipartFile file, MediaStorageService.StoredFile stored) {
        if (!asrProperties.isEnabled()) {
            return null;
        }
        if (!"wav".equals(stored.extension())) {
            log.info("非 WAV 音频跳过语音识别：{}", stored.relativePath());
            return null;
        }
        try {
            byte[] bytes = file.getBytes();
            if (!isWave(bytes)) {
                return null;
            }
            return asrClient.transcribe(bytes, "zh");
        } catch (Exception e) {
            log.warn("语音识别失败，音视频已保存，评测回退为文本规则分：{}", stored.relativePath(), e);
            return null;
        }
    }

    private static boolean isWave(byte[] bytes) {
        return bytes.length >= 12
                && bytes[0] == 'R'
                && bytes[1] == 'I'
                && bytes[2] == 'F'
                && bytes[3] == 'F'
                && bytes[8] == 'W'
                && bytes[9] == 'A'
                && bytes[10] == 'V'
                && bytes[11] == 'E';
    }

    private TrialContext buildContext(
            Trial trial,
            Task task,
            RubricData rubric,
            Map<String, Integer> stageTimes,
            Map<String, Integer> selfAssessment) {
        return TrialContext.builder()
                .taskId(task.getId())
                .scriptText(trial.getScriptText())
                .knowledgePoints(rubric.knowledgePoints())
                .dimensionWeights(rubric.weights())
                .stageTimes(stageTimes)
                .durationSeconds(resolveDurationSeconds(trial.getDurationActual(), stageTimes))
                .selfAssessment(selfAssessment)
                .audioPath(trial.getAudioPath())
                .videoPath(trial.getVideoPath())
                .build();
    }

    private Map<String, Integer> parseIntMapJson(String json) {
        if (!StringUtils.hasText(json)) {
            return Map.of();
        }
        try {
            return toIntMap(objectMapper.readTree(json));
        } catch (Exception e) {
            return Map.of();
        }
    }

    private String existingAsrText(String mediaAnalysisJson) {
        JsonNode asr = readAnalysis(mediaAnalysisJson).path("asr");
        String text = asr.path("text").asText(null);
        return StringUtils.hasText(text) ? text : null;
    }

    private Double existingAsrCer(String mediaAnalysisJson) {
        JsonNode cer = readAnalysis(mediaAnalysisJson).path("asr").path("cer");
        return cer.isNumber() ? cer.asDouble() : null;
    }

    private JsonNode readAnalysis(String json) {
        if (!StringUtils.hasText(json)) {
            return objectMapper.createObjectNode();
        }
        try {
            JsonNode node = objectMapper.readTree(json);
            return node != null && node.isObject() ? node : objectMapper.createObjectNode();
        } catch (Exception e) {
            return objectMapper.createObjectNode();
        }
    }

    /** 合并新旧媒体分析数据，保留上一次的 ASR 结果，避免上传视频后丢失语音评测 */
    private String mergeMediaAnalysis(
            String existingJson,
            MediaStorageService.StoredFile stored,
            AsrTranscriptVO transcript,
            Double cer,
            String effectiveTranscript) {
        ObjectNode root = (ObjectNode) readAnalysis(existingJson);
        String kind = stored.contentType().startsWith("video") ? "video" : "audio";
        ObjectNode media = root.putObject(kind);
        media.put("path", stored.relativePath());
        media.put("size", stored.size());
        media.put("contentType", stored.contentType());

        if (transcript != null) {
            ObjectNode asr = root.putObject("asr");
            asr.put("text", transcript.text());
            asr.put("audioSeconds", transcript.audioSeconds());
            asr.put("inferenceSeconds", transcript.inferenceSeconds());
            asr.put("language", transcript.language());
            if (cer != null) {
                asr.put("cer", round4(cer));
            }
        } else if (!root.has("asr") && StringUtils.hasText(effectiveTranscript)) {
            ObjectNode asr = root.putObject("asr");
            asr.put("text", effectiveTranscript);
            if (cer != null) {
                asr.put("cer", round4(cer));
            }
        }
        return toJson(root);
    }

    private static double round4(double value) {
        return Math.round(value * 10000) / 10000.0;
    }

    private List<TrialVO> enrich(List<Trial> trials) {
        if (trials.isEmpty()) {
            return List.of();
        }
        Map<Long, Task> tasks =
                taskMapper
                        .selectBatchIds(trials.stream().map(Trial::getTaskId).distinct().toList())
                        .stream()
                        .collect(Collectors.toMap(Task::getId, Function.identity()));
        Map<Long, SysUser> students =
                userMapper
                        .selectBatchIds(
                                trials.stream().map(Trial::getStudentId).distinct().toList())
                        .stream()
                        .collect(Collectors.toMap(SysUser::getId, Function.identity()));
        Map<Long, EvaluationReport> reports =
                reportMapper
                        .selectList(
                                Wrappers.<EvaluationReport>lambdaQuery()
                                        .in(
                                                EvaluationReport::getTrialId,
                                                trials.stream().map(Trial::getId).toList()))
                        .stream()
                        .collect(
                                Collectors.toMap(
                                        EvaluationReport::getTrialId,
                                        Function.identity(),
                                        (left, right) -> left));
        Map<Long, List<Review>> reviewsByTrial =
                reviewMapper
                        .selectList(
                                Wrappers.<Review>lambdaQuery()
                                        .in(
                                                Review::getTrialId,
                                                trials.stream().map(Trial::getId).toList()))
                        .stream()
                        .collect(Collectors.groupingBy(Review::getTrialId));
        return trials.stream()
                .map(
                        trial -> {
                            Task task = tasks.get(trial.getTaskId());
                            SysUser student = students.get(trial.getStudentId());
                            EvaluationReport report = reports.get(trial.getId());
                            List<Review> reviews =
                                    reviewsByTrial.getOrDefault(trial.getId(), List.of());
                            Review latestReview =
                                    reviews.stream()
                                            .max(Comparator.comparing(Review::getId))
                                            .orElse(null);
                            BigDecimal reviewAvg =
                                    reviews.isEmpty()
                                            ? null
                                            : reviews.stream()
                                                    .map(Review::getScore)
                                                    .reduce(BigDecimal.ZERO, BigDecimal::add)
                                                    .divide(
                                                            BigDecimal.valueOf(reviews.size()),
                                                            1,
                                                            RoundingMode.HALF_UP);
                            return TrialVO.builder()
                                    .id(trial.getId())
                                    .taskId(trial.getTaskId())
                                    .taskTitle(task == null ? null : task.getTitle())
                                    .studentId(trial.getStudentId())
                                    .studentName(
                                            student == null
                                                    ? null
                                                    : StringUtils.hasText(student.getRealName())
                                                            ? student.getRealName()
                                                            : student.getUsername())
                                    .status(trial.getStatus())
                                    .durationActual(trial.getDurationActual())
                                    .totalScore(report == null ? null : report.getTotalScore())
                                    .reviewCount((long) reviews.size())
                                    .latestReviewScore(
                                            latestReview == null ? null : latestReview.getScore())
                                    .reviewAvgScore(reviewAvg)
                                    .createdAt(trial.getCreatedAt())
                                    .build();
                        })
                .toList();
    }

    private ReportVO toReportVO(EvaluationReport report, Trial trial, Task task, SysUser student) {
        return ReportVO.builder()
                .id(report.getId())
                .trialId(trial.getId())
                .taskId(task.getId())
                .taskTitle(task.getTitle())
                .studentId(trial.getStudentId())
                .studentName(
                        student == null
                                ? null
                                : StringUtils.hasText(student.getRealName())
                                        ? student.getRealName()
                                        : student.getUsername())
                .totalScore(report.getTotalScore())
                .dimensions(parseDimensions(report.getDimensionScoresJson()))
                .issues(parseIssues(report.getIssuesJson()))
                .evaluatorType(report.getEvaluatorType())
                .createdAt(report.getCreatedAt())
                .audioUrl(
                        StringUtils.hasText(trial.getAudioPath())
                                ? "/trials/" + trial.getId() + "/media/audio"
                                : null)
                .videoUrl(
                        StringUtils.hasText(trial.getVideoPath())
                                ? "/trials/" + trial.getId() + "/media/video"
                                : null)
                .asrTranscript(existingAsrText(report.getMediaAnalysisJson()))
                .asrCer(existingAsrCer(report.getMediaAnalysisJson()))
                .build();
    }

    private List<DimensionScore> parseDimensions(String json) {
        if (!StringUtils.hasText(json)) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<DimensionScore>>() {});
        } catch (Exception e) {
            return List.of();
        }
    }

    private List<IssueItem> parseIssues(String json) {
        if (!StringUtils.hasText(json)) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<IssueItem>>() {});
        } catch (Exception e) {
            return List.of();
        }
    }

    private RubricData parseRubric(String json) {
        if (!StringUtils.hasText(json)) {
            return new RubricData(Map.of(), List.of());
        }
        try {
            JsonNode root = objectMapper.readTree(json);
            Map<Dimension, Integer> weights = new EnumMap<>(Dimension.class);
            JsonNode dimensions = root.path("dimensions");
            if (dimensions.isArray()) {
                for (JsonNode item : dimensions) {
                    Dimension.fromKey(item.path("key").asText(null))
                            .ifPresent(
                                    dimension ->
                                            weights.put(
                                                    dimension,
                                                    Math.max(1, item.path("weight").asInt(1))));
                }
            }
            List<String> knowledgePoints = new ArrayList<>();
            JsonNode points = root.path("knowledgePoints");
            if (points.isArray()) {
                for (JsonNode point : points) {
                    if (point.isTextual()) {
                        knowledgePoints.add(point.asText());
                    } else if (point.isObject() && point.hasNonNull("name")) {
                        knowledgePoints.add(point.get("name").asText());
                    }
                }
            }
            return new RubricData(weights, knowledgePoints);
        } catch (Exception e) {
            return new RubricData(Map.of(), List.of());
        }
    }

    private Map<String, Integer> toIntMap(JsonNode node) {
        if (node == null || !node.isObject()) {
            return Map.of();
        }
        Map<String, Integer> values = new LinkedHashMap<>();
        node.fields()
                .forEachRemaining(
                        entry -> {
                            if (entry.getValue().isNumber()) {
                                values.put(entry.getKey(), entry.getValue().asInt());
                            }
                        });
        return values;
    }

    private Integer resolveDurationSeconds(
            Integer durationMinutes, Map<String, Integer> stageTimes) {
        if (durationMinutes != null && durationMinutes > 0) {
            return durationMinutes * 60;
        }
        int sum =
                stageTimes.values().stream()
                        .filter(Objects::nonNull)
                        .mapToInt(Integer::intValue)
                        .sum();
        return sum > 0 ? sum : null;
    }

    private List<Map<String, Object>> suggestions(List<IssueItem> issues) {
        if (issues == null) {
            return List.of();
        }
        return issues.stream()
                .map(
                        issue ->
                                Map.<String, Object>of(
                                        "dimension", issue.getDimension(),
                                        "title", issue.getTitle(),
                                        "suggestion", issue.getSuggestion()))
                .toList();
    }

    private String toJson(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 落库的评测引擎类型：单引擎记自身代号，多引擎（规则 + 语音 + 姿态）记 {@code HYBRID}
     *
     * <p>取值来自字典 {@code evaluator_type}（RULE / ASR / POSTURE / LLM / HYBRID，见 docs/init.sql）。
     */
    private String evaluatorTypeOf(EvaluationResult result) {
        List<String> codes = result.getEvaluators();
        if (codes == null || codes.isEmpty()) {
            return "RULE";
        }
        return codes.size() == 1 ? codes.get(0) : "HYBRID";
    }

    /**
     * 把评测器产出的音视频素材合并进 {@code media_analysis_json}
     *
     * <p>保留已有的 ASR 转写信息，仅覆盖同名键（如 {@code posture}），不破坏历史报告。
     */
    private String mergeAnalysis(String existingJson, Map<String, Object> extra) {
        if (extra == null || extra.isEmpty()) {
            return existingJson;
        }
        try {
            Map<String, Object> merged = new LinkedHashMap<>();
            if (StringUtils.hasText(existingJson)) {
                merged.putAll(
                        objectMapper.readValue(
                                existingJson, new TypeReference<Map<String, Object>>() {}));
            }
            merged.putAll(extra);
            return objectMapper.writeValueAsString(merged);
        } catch (Exception e) {
            log.warn("合并媒体分析 JSON 失败，保留原值：{}", e.getMessage());
            return existingJson;
        }
    }

    private void ensureVisible(Trial trial, Task task, LoginUser current) {
        if (isAdmin(current) || Objects.equals(trial.getStudentId(), current.getId())) {
            return;
        }
        if (isTeacher(current)) {
            Clazz clazz = clazzMapper.selectById(task.getClazzId());
            if (Objects.equals(task.getCreatedBy(), current.getId())
                    || (clazz != null && Objects.equals(clazz.getTeacherId(), current.getId()))) {
                return;
            }
        }
        throw new BizException(ResultCode.FORBIDDEN, "无权查看该试讲");
    }

    private List<Long> visibleTaskIds(Long teacherId) {
        List<Long> ownedClazzIds =
                clazzMapper
                        .selectList(
                                Wrappers.<Clazz>lambdaQuery().eq(Clazz::getTeacherId, teacherId))
                        .stream()
                        .map(Clazz::getId)
                        .toList();
        return taskMapper
                .selectList(
                        Wrappers.<Task>lambdaQuery()
                                .and(
                                        w -> {
                                            w.eq(Task::getCreatedBy, teacherId);
                                            if (!ownedClazzIds.isEmpty()) {
                                                w.or().in(Task::getClazzId, ownedClazzIds);
                                            }
                                        }))
                .stream()
                .map(Task::getId)
                .toList();
    }

    private Trial findTrial(Long id) {
        Trial trial = id == null ? null : trialMapper.selectById(id);
        if (trial == null) {
            throw new BizException(ResultCode.NOT_FOUND, "试讲记录不存在");
        }
        return trial;
    }

    private Task findTask(Long id) {
        Task task = id == null ? null : taskMapper.selectById(id);
        if (task == null) {
            throw new BizException(ResultCode.NOT_FOUND, "试讲任务不存在");
        }
        return task;
    }

    private boolean isAdmin(LoginUser current) {
        return current != null
                && current.getRoles() != null
                && current.getRoles().contains(Role.ADMIN.name());
    }

    private boolean isTeacher(LoginUser current) {
        return current != null
                && current.getRoles() != null
                && current.getRoles().contains(Role.TEACHER.name());
    }

    private record RubricData(Map<Dimension, Integer> weights, List<String> knowledgePoints) {}
}
