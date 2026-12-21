package com.example.module.stats.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.common.BizException;
import com.example.common.ResultCode;
import com.example.common.enums.Role;
import com.example.module.clazz.entity.Clazz;
import com.example.module.clazz.entity.ClazzStudent;
import com.example.module.clazz.mapper.ClazzMapper;
import com.example.module.clazz.mapper.ClazzStudentMapper;
import com.example.module.evaluate.Dimension;
import com.example.module.evaluate.DimensionScore;
import com.example.module.resource.entity.QuestionBank;
import com.example.module.resource.mapper.QuestionBankMapper;
import com.example.module.review.entity.Review;
import com.example.module.review.mapper.ReviewMapper;
import com.example.module.stats.dto.ClassStatsVO;
import com.example.module.stats.dto.DimensionAvgVO;
import com.example.module.stats.dto.GlobalScoreAggregate;
import com.example.module.stats.dto.GlobalStatsVO;
import com.example.module.stats.dto.LeaderboardItemVO;
import com.example.module.stats.dto.ProgressPointVO;
import com.example.module.stats.dto.RecommendedQuestionVO;
import com.example.module.stats.dto.ScoreExportRow;
import com.example.module.stats.dto.StudentStatsVO;
import com.example.module.stats.dto.WeakDimensionVO;
import com.example.module.stats.service.StatsService;
import com.example.module.stats.support.WeaknessAdvisor;
import com.example.module.stats.support.WeaknessQuestionMatcher;
import com.example.module.task.entity.Task;
import com.example.module.task.mapper.TaskMapper;
import com.example.module.trial.entity.EvaluationReport;
import com.example.module.trial.entity.Trial;
import com.example.module.trial.mapper.EvaluationReportMapper;
import com.example.module.trial.mapper.TrialMapper;
import com.example.module.user.entity.SysUser;
import com.example.module.user.mapper.UserMapper;
import com.example.security.LoginUser;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/** 统计聚合实现（只读） */
@Service
@RequiredArgsConstructor
public class StatsServiceImpl implements StatsService {

    /*
     * 代码导读（统计与薄弱项）：
     * - 页面入口：Stats.vue；接口 stats/class、stats/student、stats/global 都在 StatsController；
     * - studentStats(): 读取学生全部报告 → dimensionAverages() → WeaknessAdvisor.analyze() → recommendQuestions()；
     * - 薄弱项只取均分低于 80 分的维度，按分数升序最多 3 项，并为每项生成可解释的 reason；
     * - 推荐题先按学生专业查题库，空结果回退全库；具体匹配交给 WeaknessQuestionMatcher；
     * - ensureStudentAccess/ensureClassAccess 做数据范围校验，不依赖前端隐藏入口。
     */
    private static final BigDecimal PASS_SCORE = BigDecimal.valueOf(60);

    private static final BigDecimal EXCELLENT_SCORE = BigDecimal.valueOf(85);

    private final ClazzMapper clazzMapper;

    private final ClazzStudentMapper clazzStudentMapper;

    private final TaskMapper taskMapper;

    private final TrialMapper trialMapper;

    private final EvaluationReportMapper reportMapper;

    private final ReviewMapper reviewMapper;

    private final UserMapper userMapper;

    private final QuestionBankMapper questionBankMapper;

    private final ObjectMapper objectMapper;

    @Override
    public ClassStatsVO classStats(Long clazzId, LoginUser current) {
        Clazz clazz = findClazz(clazzId);
        ensureClassAccess(clazz, current);

        List<Long> studentIds =
                clazzStudentMapper
                        .selectList(
                                Wrappers.<ClazzStudent>lambdaQuery()
                                        .eq(ClazzStudent::getClazzId, clazz.getId()))
                        .stream()
                        .map(ClazzStudent::getStudentId)
                        .toList();
        List<SysUser> students =
                studentIds.isEmpty() ? List.of() : userMapper.selectBatchIds(studentIds);
        Map<Long, SysUser> userMap =
                students.stream().collect(Collectors.toMap(SysUser::getId, Function.identity()));

        List<Task> tasks =
                taskMapper.selectList(
                        Wrappers.<Task>lambdaQuery().eq(Task::getClazzId, clazz.getId()));
        List<Long> taskIds = tasks.stream().map(Task::getId).toList();
        List<Trial> trials =
                taskIds.isEmpty()
                        ? List.of()
                        : trialMapper.selectList(
                                Wrappers.<Trial>lambdaQuery().in(Trial::getTaskId, taskIds));
        List<Long> trialIds = trials.stream().map(Trial::getId).toList();
        Map<Long, EvaluationReport> reports = loadReports(trialIds);

        List<BigDecimal> scores =
                reports.values().stream().map(EvaluationReport::getTotalScore).toList();
        List<Review> reviews =
                trialIds.isEmpty()
                        ? List.of()
                        : reviewMapper.selectList(
                                Wrappers.<Review>lambdaQuery().in(Review::getTrialId, trialIds));

        return ClassStatsVO.builder()
                .clazzId(clazz.getId())
                .clazzName(clazz.getName())
                .teacherName(teacherName(clazz.getTeacherId()))
                .studentCount((long) studentIds.size())
                .taskCount((long) taskIds.size())
                .trialCount((long) trials.size())
                .evaluatedCount((long) reports.size())
                .avgScore(avg(scores))
                .passRate(
                        rate(
                                scores.stream().filter(s -> s.compareTo(PASS_SCORE) >= 0).count(),
                                scores.size()))
                .excellentRate(
                        rate(
                                scores.stream()
                                        .filter(s -> s.compareTo(EXCELLENT_SCORE) >= 0)
                                        .count(),
                                scores.size()))
                .reviewCount((long) reviews.size())
                .reviewAvgScore(avg(reviews.stream().map(Review::getScore).toList()))
                .dimensions(dimensionAverages(reports.values()))
                .leaderboard(leaderboard(trials, reports, userMap))
                .build();
    }

    @Override
    public StudentStatsVO studentStats(Long studentId, LoginUser current) {
        SysUser student = studentId == null ? null : userMapper.selectById(studentId);
        if (student == null) {
            throw new BizException(ResultCode.NOT_FOUND, "学生不存在");
        }
        ensureStudentAccess(studentId, current);

        List<Trial> trials =
                trialMapper.selectList(
                        Wrappers.<Trial>lambdaQuery()
                                .eq(Trial::getStudentId, studentId)
                                .orderByAsc(Trial::getCreatedAt)
                                .orderByAsc(Trial::getId));
        List<Long> trialIds = trials.stream().map(Trial::getId).toList();
        Map<Long, EvaluationReport> reports = loadReports(trialIds);
        Map<Long, Task> tasks =
                trials.isEmpty()
                        ? Map.of()
                        : taskMapper
                                .selectBatchIds(
                                        trials.stream().map(Trial::getTaskId).distinct().toList())
                                .stream()
                                .collect(Collectors.toMap(Task::getId, Function.identity()));

        List<ProgressPointVO> progress = new ArrayList<>();
        List<BigDecimal> scores = new ArrayList<>();
        for (Trial trial : trials) {
            EvaluationReport report = reports.get(trial.getId());
            if (report == null) {
                continue;
            }
            scores.add(report.getTotalScore());
            Task task = tasks.get(trial.getTaskId());
            progress.add(
                    ProgressPointVO.builder()
                            .trialId(trial.getId())
                            .taskId(trial.getTaskId())
                            .taskTitle(task == null ? null : task.getTitle())
                            .score(report.getTotalScore())
                            .createdAt(trial.getCreatedAt())
                            .build());
        }

        List<DimensionAvgVO> dimensions = dimensionAverages(reports.values());
        List<WeaknessAdvisor.Weakness> weaknesses = WeaknessAdvisor.analyze(dimensions);

        return StudentStatsVO.builder()
                .studentId(student.getId())
                .username(student.getUsername())
                .studentName(displayName(student))
                .classNames(classNames(studentId))
                .trialCount((long) reports.size())
                .avgScore(avg(scores))
                .bestScore(
                        scores.stream()
                                .max(BigDecimal::compareTo)
                                .orElse(BigDecimal.ZERO.setScale(1)))
                .latestScore(
                        scores.isEmpty()
                                ? BigDecimal.ZERO.setScale(1)
                                : scores.get(scores.size() - 1))
                .passRate(
                        rate(
                                scores.stream().filter(s -> s.compareTo(PASS_SCORE) >= 0).count(),
                                scores.size()))
                .dimensions(dimensions)
                .progress(progress)
                .weakDimensions(
                        weaknesses.stream()
                                .map(
                                        weakness ->
                                                WeakDimensionVO.builder()
                                                        .key(weakness.key())
                                                        .name(weakness.name())
                                                        .avgScore(weakness.avgScore())
                                                        .reason(weakness.reason())
                                                        .build())
                                .toList())
                .recommendedQuestions(recommendQuestions(student, weaknesses))
                .build();
    }

    /**
     * 按薄弱维度推荐题库练习（技术方案 §2.5 9.2 的降级实现：只给列表，不做主动推送）
     *
     * <p>优先按学生所学专业（{@code sys_user.major}，与 {@code question_bank.subject} 同为一本字典）筛选候选题目，
     * 命中为空时退回全库；再由 {@link WeaknessQuestionMatcher} 按薄弱维度映射优先题型（课堂互动 → 结构化面试题， 其余 →
     * 试讲题）并优先命中维度关键词，避免专业过滤后只是「通用推荐」。
     */
    private List<RecommendedQuestionVO> recommendQuestions(
            SysUser student, List<WeaknessAdvisor.Weakness> weaknesses) {
        if (weaknesses.isEmpty()) {
            return List.of();
        }
        List<QuestionBank> pool = queryQuestions(student.getMajor());
        if (pool.isEmpty() && StringUtils.hasText(student.getMajor())) {
            pool = queryQuestions(null);
        }
        return WeaknessQuestionMatcher.match(
                        weaknesses, pool, WeaknessQuestionMatcher.MAX_RECOMMENDATIONS)
                .stream()
                .map(
                        matched -> {
                            QuestionBank question = matched.question();
                            return RecommendedQuestionVO.builder()
                                    .id(question.getId())
                                    .subject(question.getSubject())
                                    .stage(question.getStage())
                                    .type(question.getType())
                                    .content(question.getContent())
                                    .reason(matched.reason())
                                    .build();
                        })
                .toList();
    }

    private List<QuestionBank> queryQuestions(String subject) {
        LambdaQueryWrapper<QuestionBank> wrapper = Wrappers.lambdaQuery();
        if (StringUtils.hasText(subject)) {
            wrapper.eq(QuestionBank::getSubject, subject);
        }
        wrapper.orderByAsc(QuestionBank::getId);
        return questionBankMapper.selectPage(new Page<>(1, 50), wrapper).getRecords();
    }

    @Override
    public GlobalStatsVO globalStats() {
        GlobalScoreAggregate agg = reportMapper.aggregateScores(PASS_SCORE, EXCELLENT_SCORE);
        long evaluated =
                agg == null || agg.getEvaluatedCount() == null ? 0 : agg.getEvaluatedCount();
        long passed = agg == null || agg.getPassCount() == null ? 0 : agg.getPassCount();
        long excellent =
                agg == null || agg.getExcellentCount() == null ? 0 : agg.getExcellentCount();
        BigDecimal avgScore =
                agg == null || agg.getAvgScore() == null
                        ? BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP)
                        : agg.getAvgScore().setScale(1, RoundingMode.HALF_UP);
        return GlobalStatsVO.builder()
                .userCount(userMapper.selectCount(null))
                .clazzCount(clazzMapper.selectCount(null))
                .taskCount(taskMapper.selectCount(null))
                .trialCount(trialMapper.selectCount(null))
                .evaluatedCount(evaluated)
                .avgScore(avgScore)
                .passRate(rate(passed, evaluated))
                .excellentRate(rate(excellent, evaluated))
                .build();
    }

    @Override
    public List<ScoreExportRow> classScoreRows(Long clazzId, LoginUser current) {
        ClassStatsVO stats = classStats(clazzId, current);
        return stats.getLeaderboard().stream()
                .map(
                        item ->
                                ScoreExportRow.builder()
                                        .rank(item.getRank())
                                        .username(item.getUsername())
                                        .studentName(item.getStudentName())
                                        .trialCount(item.getTrialCount())
                                        .avgScore(item.getAvgScore())
                                        .bestScore(item.getBestScore())
                                        .latestScore(item.getLatestScore())
                                        .passRate(item.getPassRate())
                                        .build())
                .toList();
    }

    private List<LeaderboardItemVO> leaderboard(
            List<Trial> trials, Map<Long, EvaluationReport> reports, Map<Long, SysUser> users) {
        Map<Long, List<Trial>> byStudent =
                trials.stream()
                        .filter(trial -> reports.containsKey(trial.getId()))
                        .collect(Collectors.groupingBy(Trial::getStudentId));

        List<LeaderboardItemVO> items = new ArrayList<>();
        for (Map.Entry<Long, List<Trial>> entry : byStudent.entrySet()) {
            List<Trial> studentTrials =
                    entry.getValue().stream()
                            .sorted(
                                    Comparator.comparing(Trial::getCreatedAt)
                                            .thenComparing(Trial::getId))
                            .toList();
            List<BigDecimal> scores =
                    studentTrials.stream()
                            .map(trial -> reports.get(trial.getId()).getTotalScore())
                            .toList();
            SysUser student = users.get(entry.getKey());
            items.add(
                    LeaderboardItemVO.builder()
                            .studentId(entry.getKey())
                            .username(student == null ? null : student.getUsername())
                            .studentName(displayName(student))
                            .trialCount((long) scores.size())
                            .avgScore(avg(scores))
                            .bestScore(
                                    scores.stream()
                                            .max(BigDecimal::compareTo)
                                            .orElse(BigDecimal.ZERO))
                            .latestScore(scores.get(scores.size() - 1))
                            .passRate(
                                    rate(
                                            scores.stream()
                                                    .filter(s -> s.compareTo(PASS_SCORE) >= 0)
                                                    .count(),
                                            scores.size()))
                            .build());
        }
        items.sort(
                Comparator.comparing(LeaderboardItemVO::getAvgScore)
                        .reversed()
                        .thenComparing(LeaderboardItemVO::getBestScore, Comparator.reverseOrder())
                        .thenComparing(
                                item ->
                                        item.getStudentName() == null
                                                ? ""
                                                : item.getStudentName()));
        for (int i = 0; i < items.size(); i++) {
            items.get(i).setRank(i + 1);
        }
        return items;
    }

    private Map<Long, EvaluationReport> loadReports(List<Long> trialIds) {
        if (trialIds.isEmpty()) {
            return Map.of();
        }
        return reportMapper
                .selectList(
                        Wrappers.<EvaluationReport>lambdaQuery()
                                .in(EvaluationReport::getTrialId, trialIds))
                .stream()
                .collect(
                        Collectors.toMap(
                                EvaluationReport::getTrialId,
                                Function.identity(),
                                (left, right) -> left));
    }

    private List<DimensionAvgVO> dimensionAverages(Iterable<EvaluationReport> reports) {
        Map<String, List<Double>> values = new LinkedHashMap<>();
        for (EvaluationReport report : reports) {
            for (DimensionScore score : parseDimensions(report.getDimensionScoresJson())) {
                values.computeIfAbsent(score.getKey(), key -> new ArrayList<>())
                        .add(score.getScore());
            }
        }
        List<DimensionAvgVO> result = new ArrayList<>();
        for (Dimension dimension : Dimension.values()) {
            List<Double> scores = values.get(dimension.getKey());
            if (scores == null || scores.isEmpty()) {
                continue;
            }
            double avg = scores.stream().mapToDouble(Double::doubleValue).average().orElse(0);
            result.add(
                    DimensionAvgVO.builder()
                            .key(dimension.getKey())
                            .name(dimension.getName())
                            .avgScore(Math.round(avg * 10) / 10.0)
                            .build());
        }
        return result;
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

    private List<String> classNames(Long studentId) {
        List<Long> clazzIds =
                clazzStudentMapper
                        .selectList(
                                Wrappers.<ClazzStudent>lambdaQuery()
                                        .eq(ClazzStudent::getStudentId, studentId))
                        .stream()
                        .map(ClazzStudent::getClazzId)
                        .toList();
        if (clazzIds.isEmpty()) {
            return List.of();
        }
        return clazzMapper.selectBatchIds(clazzIds).stream().map(Clazz::getName).toList();
    }

    private void ensureClassAccess(Clazz clazz, LoginUser current) {
        if (isAdmin(current) || Objects.equals(clazz.getTeacherId(), current.getId())) {
            return;
        }
        throw new BizException(ResultCode.FORBIDDEN, "只能查看自己带的班级统计");
    }

    private void ensureStudentAccess(Long studentId, LoginUser current) {
        if (isAdmin(current) || Objects.equals(studentId, current.getId())) {
            return;
        }
        if (isTeacher(current)) {
            List<Long> clazzIds =
                    clazzStudentMapper
                            .selectList(
                                    Wrappers.<ClazzStudent>lambdaQuery()
                                            .eq(ClazzStudent::getStudentId, studentId))
                            .stream()
                            .map(ClazzStudent::getClazzId)
                            .toList();
            if (!clazzIds.isEmpty()) {
                Long count =
                        clazzMapper.selectCount(
                                Wrappers.<Clazz>lambdaQuery()
                                        .in(Clazz::getId, clazzIds)
                                        .eq(Clazz::getTeacherId, current.getId()));
                if (count > 0) {
                    return;
                }
            }
        }
        throw new BizException(ResultCode.FORBIDDEN, "无权查看该学生统计");
    }

    private Clazz findClazz(Long id) {
        Clazz clazz = id == null ? null : clazzMapper.selectById(id);
        if (clazz == null) {
            throw new BizException(ResultCode.NOT_FOUND, "班级不存在");
        }
        return clazz;
    }

    private String teacherName(Long teacherId) {
        SysUser teacher = teacherId == null ? null : userMapper.selectById(teacherId);
        return displayName(teacher);
    }

    private String displayName(SysUser user) {
        if (user == null) {
            return null;
        }
        return StringUtils.hasText(user.getRealName()) ? user.getRealName() : user.getUsername();
    }

    private BigDecimal avg(List<BigDecimal> values) {
        if (values == null || values.isEmpty()) {
            return BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP);
        }
        BigDecimal sum = values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return sum.divide(BigDecimal.valueOf(values.size()), 1, RoundingMode.HALF_UP);
    }

    private BigDecimal rate(long count, long total) {
        if (total <= 0) {
            return BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP);
        }
        return BigDecimal.valueOf(count * 100.0 / total).setScale(1, RoundingMode.HALF_UP);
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
}
