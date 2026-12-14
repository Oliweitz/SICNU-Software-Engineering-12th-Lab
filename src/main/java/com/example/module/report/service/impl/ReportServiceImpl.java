package com.example.module.report.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.example.common.BizException;
import com.example.common.ResultCode;
import com.example.common.enums.Role;
import com.example.module.clazz.entity.Clazz;
import com.example.module.clazz.mapper.ClazzMapper;
import com.example.module.evaluate.DimensionScore;
import com.example.module.evaluate.IssueItem;
import com.example.module.report.service.ReportService;
import com.example.module.task.entity.Task;
import com.example.module.task.mapper.TaskMapper;
import com.example.module.trial.dto.ReportVO;
import com.example.module.trial.entity.EvaluationReport;
import com.example.module.trial.entity.Trial;
import com.example.module.trial.mapper.EvaluationReportMapper;
import com.example.module.trial.mapper.TrialMapper;
import com.example.module.user.entity.SysUser;
import com.example.module.user.mapper.UserMapper;
import com.example.security.LoginUser;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/** 评测报告查询实现（只读） */
@Service
@RequiredArgsConstructor
public class ReportServiceImpl implements ReportService {

    private final EvaluationReportMapper reportMapper;

    private final TrialMapper trialMapper;

    private final TaskMapper taskMapper;

    private final ClazzMapper clazzMapper;

    private final UserMapper userMapper;

    private final ObjectMapper objectMapper;

    @Override
    public ReportVO getByTrialId(Long trialId, LoginUser current) {
        Trial trial = trialId == null ? null : trialMapper.selectById(trialId);
        if (trial == null) {
            throw new BizException(ResultCode.NOT_FOUND, "试讲记录不存在");
        }
        Task task = taskMapper.selectById(trial.getTaskId());
        ensureVisible(trial, task, current);

        EvaluationReport report =
                reportMapper.selectOne(
                        Wrappers.<EvaluationReport>lambdaQuery()
                                .eq(EvaluationReport::getTrialId, trialId));
        if (report == null) {
            throw new BizException(ResultCode.NOT_FOUND, "评测报告尚未生成");
        }
        SysUser student = userMapper.selectById(trial.getStudentId());
        JsonNode analysis = readAnalysis(report);
        JsonNode liveEvaluation = analysis.path("liveEvaluation");
        JsonNode classroomBehavior = analysis.path("classroomBehavior");
        return ReportVO.builder()
                .id(report.getId())
                .trialId(trial.getId())
                .taskId(trial.getTaskId())
                .taskTitle(task == null ? null : task.getTitle())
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
                .asrTranscript(asrText(report))
                .asrCer(asrCer(report))
                .asrNote(asrNote(report))
                .liveEvaluation(liveEvaluation.isObject() ? liveEvaluation : null)
                .classroomBehavior(classroomBehavior.isObject() ? classroomBehavior : null)
                .build();
    }

    /** AsrEvaluator 写入的是扁平键 asrText；兼容早期嵌套结构 asr.text */
    private String asrText(EvaluationReport report) {
        JsonNode root = readAnalysis(report);
        String text = root.path("asrText").asText(null);
        if (!StringUtils.hasText(text)) {
            text = root.path("asr").path("text").asText(null);
        }
        return StringUtils.hasText(text) ? text : null;
    }

    /** AsrEvaluator 写入的是扁平键 cer；兼容早期嵌套结构 asr.cer */
    private Double asrCer(EvaluationReport report) {
        JsonNode root = readAnalysis(report);
        JsonNode cer = root.path("cer");
        if (!cer.isNumber()) {
            cer = root.path("asr").path("cer");
        }
        return cer.isNumber() ? cer.asDouble() : null;
    }

    /** 未做语音识别时的原因说明（AsrEvaluator 写入的 asrNote） */
    private String asrNote(EvaluationReport report) {
        String note = readAnalysis(report).path("asrNote").asText(null);
        return StringUtils.hasText(note) ? note : null;
    }

    private JsonNode readAnalysis(EvaluationReport report) {
        String json = report.getMediaAnalysisJson();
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

    private void ensureVisible(Trial trial, Task task, LoginUser current) {
        if (isAdmin(current) || Objects.equals(trial.getStudentId(), current.getId())) {
            return;
        }
        if (isTeacher(current) && task != null) {
            Clazz clazz = clazzMapper.selectById(task.getClazzId());
            if (Objects.equals(task.getCreatedBy(), current.getId())
                    || (clazz != null && Objects.equals(clazz.getTeacherId(), current.getId()))) {
                return;
            }
        }
        throw new BizException(ResultCode.FORBIDDEN, "无权查看该报告");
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
