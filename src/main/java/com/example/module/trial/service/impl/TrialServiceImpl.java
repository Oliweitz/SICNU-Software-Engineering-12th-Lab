package com.example.module.trial.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.common.BizException;
import com.example.common.PageResult;
import com.example.common.ResultCode;
import com.example.common.enums.Role;
import com.example.common.storage.MediaKind;
import com.example.common.storage.MediaTranscodePaths;
import com.example.common.storage.MediaTranscodeService;
import com.example.common.storage.StorageService;
import com.example.common.storage.StoredFile;
import com.example.module.asr.support.AsrContextBinder;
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
import com.example.module.evaluate.SentenceFeedback;
import com.example.module.evaluate.TrialContext;
import com.example.module.evaluate.client.EvaluationClient;
import com.example.module.evaluate.support.BoardImageAnalyzer;
import com.example.module.evaluate.support.PoseFrame;
import com.example.module.evaluate.support.PosePoint;
import com.example.module.evaluate.support.SentenceFeedbackAnalyzer;
import com.example.module.notification.service.NotificationService;
import com.example.module.review.entity.Review;
import com.example.module.review.mapper.ReviewMapper;
import com.example.module.task.entity.Task;
import com.example.module.task.mapper.TaskMapper;
import com.example.module.trial.dto.PostureFramesRequest;
import com.example.module.trial.dto.ReportVO;
import com.example.module.trial.dto.TrialDetailVO;
import com.example.module.trial.dto.TrialMediaFile;
import com.example.module.trial.dto.TrialMediaVO;
import com.example.module.trial.dto.TrialSubmitRequest;
import com.example.module.trial.dto.TrialVO;
import com.example.module.trial.entity.EvaluationReport;
import com.example.module.trial.entity.Trial;
import com.example.module.trial.mapper.EvaluationReportMapper;
import com.example.module.trial.mapper.TrialMapper;
import com.example.module.trial.service.TrialService;
import com.example.module.user.entity.SysUser;
import com.example.module.user.mapper.UserMapper;
import com.example.security.LoginUser;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** 试讲提交与查询实现 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TrialServiceImpl implements TrialService {

    /*
     * 代码导读（试讲提交、媒体与重评测）：
     * - 前端入口：TrialSubmit.vue 提交；Trials.vue 音视频抽屉；ReportDetail.vue 重新评测、板书与姿态；
     * - submit(): 校验状态/截止时间 → 检查本班/本组资格 → 防重复提交 → 落 trial → 事务外初始评测 → 落报告；
     * - reEvaluate() 先 ensureCanEditMedia()；reEvaluateInternal() 给异步 ASR 任务内部调用，两者共用 doReEvaluate()；
     * - buildContext(): 从数据库重建试讲稿、环节、自评、媒体、板书指标和 poseFrames，并由 AsrContextBinder 绑定当前音频的 ASR 结果；
     * - 异步 ASR 由 module/asr 下的 AsrTaskService 幂等创建、AsrTaskDispatcher 调度、AsrTaskRunner 执行，完成后回调 reEvaluateInternal()；
     * - submitPostureFrames(): 保存浏览器抽帧后重评；uploadMedia(): 落文件并异步转码；
     * - 事务边界：评测放事务外，报告落库用短事务；失败清理刚创建的 trial；
     * - 证书、薄弱项通知是尽力而为，失败只记日志，不影响报告返回。
     */
    private static final String STATUS_PUBLISHED = "PUBLISHED";

    private static final String TRIAL_SUBMITTED = "SUBMITTED";

    private static final String TRIAL_EVALUATED = "EVALUATED";

    /** 浏览器端上报的视频姿态关键点帧上限（约覆盖 10 分钟视频每 1 秒一帧） */
    private static final int MAX_POSTURE_FRAMES = 600;

    /** 参与教姿教态计算的 7 个关键点（与 PostureMetrics 常量一致，其余字段一律丢弃） */
    private static final Set<String> POSE_POINT_NAMES =
            Set.of(
                    "nose",
                    "left_shoulder",
                    "right_shoulder",
                    "left_wrist",
                    "right_wrist",
                    "left_hip",
                    "right_hip");

    private final TrialMapper trialMapper;

    private final EvaluationReportMapper reportMapper;

    private final TaskMapper taskMapper;

    private final ClazzMapper clazzMapper;

    private final ClazzStudentMapper clazzStudentMapper;

    private final ClazzGroupStudentMapper clazzGroupStudentMapper;

    private final UserMapper userMapper;

    private final ReviewMapper reviewMapper;

    private final CertificateService certificateService;

    private final NotificationService notificationService;

    private final EvaluationClient evaluationClient;

    private final ObjectMapper objectMapper;

    private final StorageService storageService;

    private final MediaTranscodeService mediaTranscodeService;

    private final AsrContextBinder asrContextBinder;

    private final TransactionTemplate transactionTemplate;

    @Override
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
        try {
            transactionTemplate.executeWithoutResult(status -> trialMapper.insert(trial));
        } catch (DuplicateKeyException e) {
            throw new BizException(ResultCode.CONFLICT, "该任务已提交过试讲，不能重复提交");
        }

        RubricData rubric = parseRubric(task.getRubricJson());
        Map<String, Integer> stageTimes = toIntMap(request.getStageTimes());
        Map<String, Integer> selfAssessment = toIntMap(request.getSelfAssessment());
        Integer durationSeconds = resolveDurationSeconds(request.getDurationActual(), stageTimes);

        TrialContext context =
                TrialContext.builder()
                        .taskId(task.getId())
                        .scriptText(trial.getScriptText())
                        .knowledgePoints(rubric.knowledgePoints())
                        .dimensionWeights(rubric.weights())
                        .stageTimes(stageTimes)
                        .durationSeconds(durationSeconds)
                        .selfAssessment(selfAssessment)
                        .build();

        // 评测可能调用 LLM / ASR / 姿态识别（可达数十秒），必须在数据库事务外执行，
        // 避免并发提交时占满连接池并长时间持有事务
        EvaluationResult result;
        try {
            result = evaluationClient.evaluate(context);
        } catch (RuntimeException e) {
            cleanupFailedTrial(trial.getId());
            throw e;
        }
        if (!result.evaluated()) {
            // 未评测不能落报告，否则会被进步曲线 / 达标判定当作 0 分
            cleanupFailedTrial(trial.getId());
            throw new BizException(ResultCode.BUSINESS_ERROR, "评测未完成：请补充试讲稿与环节时长");
        }

        EvaluationReport report = new EvaluationReport();
        report.setTrialId(trial.getId());
        fillReport(report, result, trial);
        try {
            transactionTemplate.executeWithoutResult(
                    status -> {
                        reportMapper.insert(report);
                        trial.setStatus(TRIAL_EVALUATED);
                        trialMapper.updateById(trial);
                    });
        } catch (RuntimeException e) {
            cleanupFailedTrial(trial.getId());
            throw e;
        }

        try {
            certificateService.issueIfQualified(
                    trial.getId(), trial.getStudentId(), task.getId(), result.getDimensions());
        } catch (Exception e) {
            // 证书颁发失败不应回滚试讲与评测报告
            log.warn("证书自动颁发失败: trialId={}, studentId={}", trial.getId(), trial.getStudentId(), e);
        }
        try {
            notificationService.pushWeakness(
                    trial.getStudentId(), trial.getId(), result.getDimensions());
        } catch (Exception e) {
            // 通知失败不影响评测结果返回
            log.warn("薄弱项通知推送失败: trialId={}, studentId={}", trial.getId(), trial.getStudentId(), e);
        }

        SysUser student = userMapper.selectById(current.getId());
        return toReportVo(report, trial, task, student);
    }

    /** 评测或落报告失败时物理删除刚插入的试讲记录，允许用户重试且不占用唯一键 */
    private void cleanupFailedTrial(Long trialId) {
        try {
            trialMapper.hardDeleteById(trialId);
        } catch (Exception e) {
            log.warn("清理失败试讲记录失败: trialId={}", trialId, e);
        }
    }

    @Override
    public PageResult<TrialVO> pageTrials(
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
    public TrialDetailVO getDetail(Long id, LoginUser current) {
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
                .report(report == null ? null : toReportVo(report, trial, task, student))
                .build();
    }

    @Override
    @Transactional
    public TrialMediaVO uploadMedia(
            Long trialId, String kind, MultipartFile file, LoginUser current) {
        Trial trial = findTrial(trialId);
        MediaKind mediaKind = MediaKind.fromCode(kind);
        ensureCanEditMedia(trial, current);

        StoredFile stored = storageService.store(mediaKind, "trial-media", file);
        String previous;
        if (mediaKind == MediaKind.AUDIO) {
            previous = trial.getAudioPath();
            trial.setAudioPath(stored.relativePath());
        } else if (mediaKind == MediaKind.VIDEO) {
            previous = trial.getVideoPath();
            trial.setVideoPath(stored.relativePath());
        } else if (mediaKind == MediaKind.BOARD) {
            previous = trial.getBoardPath();
            trial.setBoardPath(stored.relativePath());
        } else {
            deleteQuietly(stored.relativePath());
            throw new BizException(ResultCode.BAD_REQUEST, "该接口不支持教学资源附件");
        }
        try {
            trialMapper.updateById(trial);
        } catch (RuntimeException e) {
            deleteQuietly(stored.relativePath());
            throw e;
        }
        registerUploadCleanup(previous, stored.relativePath(), mediaKind);
        // 异步转码：音频转 16kHz WAV（ASR/音量分析），视频转 MP4（跨浏览器回放）；
        // 未安装 FFmpeg 时自动跳过，不影响上传结果
        mediaTranscodeService.transcodeAsync(stored.relativePath(), mediaKind);
        log.info(
                "试讲媒体上传成功：trialId={}, kind={}, size={}B",
                trial.getId(),
                mediaKind.getCode(),
                stored.sizeBytes());

        return TrialMediaVO.builder()
                .trialId(trial.getId())
                .kind(mediaKind.getCode())
                .fileName(stored.originalFileName())
                .sizeBytes(stored.sizeBytes())
                .url("/api/v1/trials/" + trial.getId() + "/media/" + mediaKind.getCode())
                .build();
    }

    @Override
    public TrialMediaFile loadMedia(Long trialId, String kind, LoginUser current) {
        Trial trial = findTrial(trialId);
        Task task = findTask(trial.getTaskId());
        ensureVisible(trial, task, current);

        MediaKind mediaKind = MediaKind.fromCode(kind);
        String relativePath =
                switch (mediaKind) {
                    case AUDIO -> trial.getAudioPath();
                    case VIDEO -> trial.getVideoPath();
                    case BOARD -> trial.getBoardPath();
                    case RESOURCE -> null;
                };
        if (!StringUtils.hasText(relativePath)) {
            String message =
                    switch (mediaKind) {
                        case AUDIO -> "该试讲还没有上传音频";
                        case VIDEO -> "该试讲还没有上传视频";
                        case BOARD -> "该试讲还没有上传板书截图";
                        case RESOURCE -> "该接口不支持教学资源附件";
                    };
            throw new BizException(ResultCode.NOT_FOUND, message);
        }
        if (mediaKind == MediaKind.VIDEO) {
            // 优先回放转码后的 MP4：Safari 等浏览器不能播放 WebM
            relativePath = mediaTranscodeService.preferPlayableVideo(relativePath);
        }
        Path path = storageService.locate(relativePath);
        return new TrialMediaFile(path, contentTypeOf(relativePath, mediaKind), fileNameOf(path));
    }

    @Override
    public ReportVO reEvaluate(Long trialId, LoginUser current) {
        Trial trial = findTrial(trialId);
        Task task = findTask(trial.getTaskId());
        ensureCanEditMedia(trial, current);
        return doReEvaluate(trial, task);
    }

    @Override
    public ReportVO reEvaluateInternal(Long trialId) {
        Trial trial = findTrial(trialId);
        Task task = findTask(trial.getTaskId());
        return doReEvaluate(trial, task);
    }

    /** 公共入口负责鉴权，ASR 内部入口负责调用；实际评测与落库只保留这一份实现。 */
    private ReportVO doReEvaluate(Trial trial, Task task) {
        // 外部评测在事务外执行
        EvaluationResult result = evaluationClient.evaluate(buildContext(trial, task));
        if (!result.evaluated()) {
            throw new BizException(ResultCode.BUSINESS_ERROR, "评测未完成：请补充试讲稿与环节时长");
        }

        EvaluationReport report = saveReport(trial, result);

        try {
            certificateService.issueIfQualified(
                    trial.getId(), trial.getStudentId(), task.getId(), result.getDimensions());
        } catch (Exception e) {
            log.warn("证书自动颁发失败: trialId={}, studentId={}", trial.getId(), trial.getStudentId(), e);
        }
        try {
            notificationService.pushWeakness(
                    trial.getStudentId(), trial.getId(), result.getDimensions());
        } catch (Exception e) {
            log.warn("薄弱项通知推送失败: trialId={}, studentId={}", trial.getId(), trial.getStudentId(), e);
        }

        log.info(
                "试讲重新评测完成：trialId={}, evaluators={}, totalScore={}",
                trial.getId(),
                result.getEvaluators(),
                result.getTotalScore());
        SysUser student = userMapper.selectById(trial.getStudentId());
        return toReportVo(report, trial, task, student);
    }

    @Override
    public ReportVO submitPostureFrames(
            Long trialId, PostureFramesRequest request, LoginUser current) {
        Trial trial = findTrial(trialId);
        ensureCanEditMedia(trial, current);
        if (request == null || request.getFrames() == null) {
            throw new BizException(ResultCode.BAD_REQUEST, "缺少姿态关键点帧");
        }
        if (request.getFrames().size() > MAX_POSTURE_FRAMES) {
            throw new BizException(
                    ResultCode.BAD_REQUEST, "姿态关键点帧过多，最多 " + MAX_POSTURE_FRAMES + " 帧");
        }
        List<PoseFrame> frames = normalizePoseFrames(request);
        if (frames.size() < 2) {
            throw new BizException(ResultCode.BAD_REQUEST, "有效姿态关键点帧不足 2 帧，请确认视频中有完整人像");
        }
        trial.setPoseFramesJson(toJson(frames));
        trialMapper.updateById(trial);
        log.info("保存浏览器姿态关键点帧：trialId={}, frames={}", trialId, frames.size());
        // 合并进重新评测：PostureEvaluator 读取 ctx.poseFrames 产出教姿教态维度
        return reEvaluate(trialId, current);
    }

    /** 过滤未知关键点与非有限坐标，转成评测引擎的 PoseFrame 列表 */
    private List<PoseFrame> normalizePoseFrames(PostureFramesRequest request) {
        List<PoseFrame> frames = new ArrayList<>();
        for (PostureFramesRequest.Frame frame : request.getFrames()) {
            if (frame == null || frame.getPoints() == null) {
                continue;
            }
            Map<String, PosePoint> points = new LinkedHashMap<>();
            for (Map.Entry<String, PostureFramesRequest.Point> entry :
                    frame.getPoints().entrySet()) {
                PostureFramesRequest.Point point = entry.getValue();
                if (point == null
                        || !POSE_POINT_NAMES.contains(entry.getKey())
                        || !Double.isFinite(point.getX())
                        || !Double.isFinite(point.getY())) {
                    continue;
                }
                double score = Double.isFinite(point.getScore()) ? point.getScore() : 0.0;
                points.put(
                        entry.getKey(),
                        new PosePoint(point.getX(), point.getY(), clamp(score, 0.0, 1.0)));
            }
            if (!points.isEmpty()) {
                frames.add(new PoseFrame(Math.max(0, frame.getTimestampMs()), points));
            }
        }
        return frames;
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    /** 读取 trial.pose_frames_json；为空或解析失败时返回 null（PostureEvaluator 回退自评） */
    private List<PoseFrame> parsePoseFrames(String json) {
        if (!StringUtils.hasText(json)) {
            return null;
        }
        try {
            List<PoseFrame> frames =
                    objectMapper.readValue(json, new TypeReference<List<PoseFrame>>() {});
            return frames == null || frames.isEmpty() ? null : frames;
        } catch (Exception e) {
            log.warn("解析姿态关键点帧失败，忽略：{}", e.getMessage());
            return null;
        }
    }

    /** 重评测落报告（短事务）：已有报告则更新，否则插入；并发插入冲突时回退为更新 */
    private EvaluationReport saveReport(Trial trial, EvaluationResult result) {
        try {
            return transactionTemplate.execute(
                    status -> {
                        EvaluationReport existing =
                                reportMapper.selectOne(
                                        Wrappers.<EvaluationReport>lambdaQuery()
                                                .eq(EvaluationReport::getTrialId, trial.getId()));
                        boolean insert = existing == null;
                        EvaluationReport report = insert ? new EvaluationReport() : existing;
                        if (insert) {
                            report.setTrialId(trial.getId());
                        }
                        fillReport(report, result, trial);
                        if (insert) {
                            reportMapper.insert(report);
                        } else {
                            reportMapper.updateById(report);
                        }
                        if (!TRIAL_EVALUATED.equals(trial.getStatus())) {
                            trial.setStatus(TRIAL_EVALUATED);
                            trialMapper.updateById(trial);
                        }
                        return report;
                    });
        } catch (DuplicateKeyException e) {
            EvaluationReport existing =
                    reportMapper.selectOne(
                            Wrappers.<EvaluationReport>lambdaQuery()
                                    .eq(EvaluationReport::getTrialId, trial.getId()));
            if (existing == null) {
                throw e;
            }
            fillReport(existing, result, trial);
            transactionTemplate.executeWithoutResult(
                    status -> {
                        reportMapper.updateById(existing);
                        if (!TRIAL_EVALUATED.equals(trial.getStatus())) {
                            trial.setStatus(TRIAL_EVALUATED);
                            trialMapper.updateById(trial);
                        }
                    });
            return existing;
        }
    }

    /** 上传文件与事务一致：提交后才删除旧文件；事务回滚则清理新文件 */
    private void registerUploadCleanup(String previous, String storedPath, MediaKind mediaKind) {
        boolean deletePrevious = StringUtils.hasText(previous) && !previous.equals(storedPath);
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            if (deletePrevious) {
                deletePreviousWithDerived(previous, mediaKind);
            }
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCompletion(int status) {
                        if (status == TransactionSynchronization.STATUS_COMMITTED) {
                            if (deletePrevious) {
                                deletePreviousWithDerived(previous, mediaKind);
                            }
                        } else {
                            deleteQuietly(storedPath);
                        }
                    }
                });
    }

    /** 删除被替换的原始文件及其转码产物，避免对象存储残留 */
    private void deletePreviousWithDerived(String previous, MediaKind mediaKind) {
        deleteQuietly(previous);
        if (MediaTranscodePaths.needsTranscode(mediaKind, previous)) {
            deleteQuietly(MediaTranscodePaths.derivedPath(mediaKind, previous));
        }
    }

    private void deleteQuietly(String relativePath) {
        try {
            storageService.delete(relativePath);
        } catch (Exception e) {
            log.warn("清理媒体文件失败: path={}", relativePath, e);
        }
    }

    /** 统一填充报告字段，提交与重评测共用，避免两处规则漂移 */
    private void fillReport(EvaluationReport report, EvaluationResult result, Trial trial) {
        report.setTotalScore(
                BigDecimal.valueOf(result.getTotalScore()).setScale(1, RoundingMode.HALF_UP));
        report.setDimensionScoresJson(toJson(result.getDimensions()));
        report.setIssuesJson(toJson(result.getIssues()));
        report.setSuggestionsJson(toJson(suggestions(result.getIssues())));
        report.setSentenceFeedbackJson(toJson(sentenceFeedbacks(result, trial)));
        report.setEvaluatorType(evaluatorTypeOf(result));
        report.setMediaAnalysisJson(
                mergeAnalysis(report.getMediaAnalysisJson(), result.getMediaAnalysis()));
    }

    /** 逐句建议：原文逐句检查，已做 ASR 时把识别文本一并传入用于偏差比对 */
    private List<SentenceFeedback> sentenceFeedbacks(EvaluationResult result, Trial trial) {
        Object asrText =
                result.getMediaAnalysis() == null ? null : result.getMediaAnalysis().get("asrText");
        return SentenceFeedbackAnalyzer.analyze(
                trial.getScriptText(), asrText instanceof String text ? text : null);
    }

    /**
     * 落库的评测引擎类型：单引擎记自身代号，多引擎（规则 + 语音等）记 {@code HYBRID}
     *
     * <p>取值来自字典 {@code evaluator_type}，见 docs/init.sql。
     */
    private String evaluatorTypeOf(EvaluationResult result) {
        List<String> codes = result.getEvaluators();
        if (codes == null || codes.isEmpty()) {
            return "RULE";
        }
        return codes.size() == 1 ? codes.get(0) : "HYBRID";
    }

    /** 由已落库的试讲记录重建评测上下文（重评测用，音视频路径一并带上） */
    private TrialContext buildContext(Trial trial, Task task) {
        RubricData rubric = parseRubric(task.getRubricJson());
        Map<String, Integer> stageTimes = parseIntMap(trial.getStageTimesJson());
        Map<String, Integer> selfAssessment = parseIntMap(trial.getSelfAssessmentJson());
        TrialContext.TrialContextBuilder builder =
                TrialContext.builder()
                        .taskId(task.getId())
                        .scriptText(trial.getScriptText())
                        .knowledgePoints(rubric.knowledgePoints())
                        .dimensionWeights(rubric.weights())
                        .stageTimes(stageTimes)
                        .durationSeconds(
                                resolveDurationSeconds(trial.getDurationActual(), stageTimes))
                        .selfAssessment(selfAssessment)
                        .audioPath(mediaTranscodeService.preferDerivedAudio(trial.getAudioPath()))
                        .videoPath(trial.getVideoPath())
                        .boardImagePath(trial.getBoardPath())
                        .boardMetrics(boardMetrics(trial.getBoardPath()))
                        .poseFrames(parsePoseFrames(trial.getPoseFramesJson()));
        asrContextBinder.bind(builder, trial.getId(), trial.getAudioPath());
        return builder.build();
    }

    /** 读取板书截图并计算整洁度指标；未上传或图片损坏时返回 null，板书维度回退规则分 */
    private Map<String, Double> boardMetrics(String boardPath) {
        if (!StringUtils.hasText(boardPath)) {
            return null;
        }
        try {
            Map<String, Double> metrics =
                    BoardImageAnalyzer.analyze(storageService.read(boardPath));
            return metrics.isEmpty() ? null : metrics;
        } catch (Exception e) {
            log.warn("板书截图分析失败，回退规则分：path={}, reason={}", boardPath, e.getMessage());
            return null;
        }
    }

    /** 解析 {@code {"导入":120,...}} 形式的 JSON 为有序整数 Map；非法或空返回空 Map */
    private Map<String, Integer> parseIntMap(String json) {
        if (!StringUtils.hasText(json)) {
            return Map.of();
        }
        try {
            return toIntMap(objectMapper.readTree(json));
        } catch (Exception e) {
            log.warn("解析试讲 JSON 字段失败，按空处理：{}", e.getMessage());
            return Map.of();
        }
    }

    /** 只有试讲本人或管理员可以上传音视频 / 触发重评测 */
    private void ensureCanEditMedia(Trial trial, LoginUser current) {
        if (current != null && Objects.equals(trial.getStudentId(), current.getId())) {
            return;
        }
        if (isAdmin(current)) {
            return;
        }
        throw new BizException(ResultCode.FORBIDDEN, "只有试讲本人可以上传音视频/板书或重新评测");
    }

    /** 由扩展名推断响应 Content-Type（下载 / 播放用） */
    private String contentTypeOf(String relativePath, MediaKind kind) {
        int dot = relativePath.lastIndexOf('.');
        String extension = dot < 0 ? "" : relativePath.substring(dot + 1).toLowerCase(Locale.ROOT);
        return switch (extension) {
            case "wav" -> "audio/wav";
            case "mp3" -> "audio/mpeg";
            case "m4a" -> "audio/mp4";
            case "aac" -> "audio/aac";
            case "ogg" -> "audio/ogg";
            case "mp4" -> "video/mp4";
            case "webm" -> "video/webm";
            case "mov" -> "video/quicktime";
            case "mkv" -> "video/x-matroska";
            case "png" -> "image/png";
            case "jpg", "jpeg" -> "image/jpeg";
            default ->
                    switch (kind) {
                        case AUDIO -> "audio/*";
                        case VIDEO -> "video/*";
                        case BOARD -> "image/*";
                        case RESOURCE -> "application/octet-stream";
                    };
        };
    }

    /** 下载文件名：trial-<id>-<kind>.<ext>，不暴露服务器上的 UUID 文件名 */
    private String fileNameOf(Path path) {
        Path fileName = path.getFileName();
        return fileName == null ? "file" : fileName.toString();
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
                                    .audioAvailable(StringUtils.hasText(trial.getAudioPath()))
                                    .videoAvailable(StringUtils.hasText(trial.getVideoPath()))
                                    .createdAt(trial.getCreatedAt())
                                    .build();
                        })
                .toList();
    }

    private ReportVO toReportVo(EvaluationReport report, Trial trial, Task task, SysUser student) {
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
                                ? "/api/v1/trials/" + trial.getId() + "/media/audio"
                                : null)
                .videoUrl(
                        StringUtils.hasText(trial.getVideoPath())
                                ? "/api/v1/trials/" + trial.getId() + "/media/video"
                                : null)
                .boardUrl(
                        StringUtils.hasText(trial.getBoardPath())
                                ? "/api/v1/trials/" + trial.getId() + "/media/board"
                                : null)
                .sentenceFeedbacks(parseSentenceFeedbacks(report.getSentenceFeedbackJson()))
                .boardAnalysis(nestedObject(report.getMediaAnalysisJson(), "board"))
                .asrTranscript(existingAsrText(report.getMediaAnalysisJson()))
                .asrCer(existingAsrCer(report.getMediaAnalysisJson()))
                .asrNote(existingAsrNote(report.getMediaAnalysisJson()))
                .volume(nestedObject(report.getMediaAnalysisJson(), "volume"))
                .posture(nestedObject(report.getMediaAnalysisJson(), "posture"))
                .liveEvaluation(nestedObject(report.getMediaAnalysisJson(), "liveEvaluation"))
                .classroomBehavior(nestedObject(report.getMediaAnalysisJson(), "classroomBehavior"))
                .build();
    }

    private JsonNode nestedObject(String json, String key) {
        JsonNode node = readAnalysis(json).path(key);
        return node.isObject() ? node : null;
    }

    /** 从 media_analysis_json 读取 ASR 识别文本（{@code AsrEvaluator} 写入的扁平结构） */
    private String existingAsrText(String mediaAnalysisJson) {
        JsonNode node = readAnalysis(mediaAnalysisJson);
        String text = node.path("asrText").asText(null);
        return StringUtils.hasText(text) ? text : null;
    }

    /** 从 media_analysis_json 读取字错率（0~1） */
    private Double existingAsrCer(String mediaAnalysisJson) {
        JsonNode cer = readAnalysis(mediaAnalysisJson).path("cer");
        return cer.isNumber() ? cer.asDouble() : null;
    }

    /** 未做语音识别时的原因说明（{@code AsrEvaluator} 写入的 asrNote） */
    private String existingAsrNote(String mediaAnalysisJson) {
        String note = readAnalysis(mediaAnalysisJson).path("asrNote").asText(null);
        return StringUtils.hasText(note) ? note : null;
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

    /** 解析逐句建议 JSON（旧报告没有该字段时返回空列表） */
    private List<SentenceFeedback> parseSentenceFeedbacks(String json) {
        if (!StringUtils.hasText(json)) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<SentenceFeedback>>() {});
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
        node.properties()
                .forEach(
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
     * 把评测器产出的音视频素材合并进 {@code media_analysis_json}
     *
     * <p>保留板书、姿态等其他素材。只要本次产生了新的 ASR 状态，就整体替换旧 ASR 字段，避免换音频后残留旧文本或 CER。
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
            if (extra.containsKey("asrText") || extra.containsKey("asrNote")) {
                merged.remove("asrText");
                merged.remove("cer");
                merged.remove("audioSeconds");
                merged.remove("inferenceSeconds");
                merged.remove("language");
                merged.remove("asrNote");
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
