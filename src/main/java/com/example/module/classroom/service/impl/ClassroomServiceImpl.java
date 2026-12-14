package com.example.module.classroom.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.example.common.BizException;
import com.example.common.ResultCode;
import com.example.common.enums.Role;
import com.example.module.classroom.dto.ClassroomCreateRequest;
import com.example.module.classroom.dto.ClassroomEventVO;
import com.example.module.classroom.dto.ClassroomScriptEvent;
import com.example.module.classroom.dto.ClassroomSessionVO;
import com.example.module.classroom.entity.ClassroomSession;
import com.example.module.classroom.entity.StudentBehaviorEvent;
import com.example.module.classroom.event.ClassroomEndedEvent;
import com.example.module.classroom.event.ClassroomEventRecordedEvent;
import com.example.module.classroom.mapper.ClassroomSessionMapper;
import com.example.module.classroom.mapper.StudentBehaviorEventMapper;
import com.example.module.classroom.service.ClassroomScriptGenerator;
import com.example.module.classroom.service.ClassroomService;
import com.example.module.clazz.entity.Clazz;
import com.example.module.clazz.mapper.ClazzMapper;
import com.example.module.dict.dto.DictItemVO;
import com.example.module.dict.service.DictService;
import com.example.module.task.entity.Task;
import com.example.module.task.mapper.TaskMapper;
import com.example.module.trial.entity.EvaluationReport;
import com.example.module.trial.entity.Trial;
import com.example.module.trial.mapper.EvaluationReportMapper;
import com.example.module.trial.mapper.TrialMapper;
import com.example.module.user.entity.SysUser;
import com.example.module.user.mapper.UserMapper;
import com.example.security.LoginUser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/** 虚拟课堂实现 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ClassroomServiceImpl implements ClassroomService {

    private final ClassroomSessionMapper sessionMapper;

    private final StudentBehaviorEventMapper eventMapper;

    private final TrialMapper trialMapper;

    private final EvaluationReportMapper reportMapper;

    private final TaskMapper taskMapper;

    private final ClazzMapper clazzMapper;

    private final UserMapper userMapper;

    private final DictService dictService;

    private final ObjectMapper objectMapper;

    private final ApplicationEventPublisher eventPublisher;

    @Override
    @Transactional
    public ClassroomSessionVO create(ClassroomCreateRequest request, LoginUser current) {
        Trial trial = findTrial(request.getTrialId());
        Task task = findTask(trial.getTaskId());
        ensureAccess(trial, task, current);
        validateMode(request.getMode());

        int studentCount = request.getStudentCount() == null ? 30 : request.getStudentCount();
        List<ClassroomScriptEvent> script = ClassroomScriptGenerator.generate(studentCount);
        ClassroomSession session = new ClassroomSession();
        session.setTrialId(trial.getId());
        session.setStudentCount(studentCount);
        session.setMode(request.getMode().trim());
        try {
            session.setScriptJson(objectMapper.writeValueAsString(script));
        } catch (Exception e) {
            throw new BizException(ResultCode.INTERNAL_ERROR, "虚拟课堂脚本生成失败");
        }
        session.setStartedAt(LocalDateTime.now());
        sessionMapper.insert(session);
        return toVO(session);
    }

    @Override
    public ClassroomSessionVO detail(Long id, LoginUser current) {
        ClassroomSession session = findSession(id);
        ensureAccess(
                findTrial(session.getTrialId()),
                findTask(findTrial(session.getTrialId()).getTaskId()),
                current);
        return toVO(session);
    }

    @Override
    public List<ClassroomEventVO> events(Long id, LoginUser current) {
        ClassroomSession session = findSession(id);
        Trial trial = findTrial(session.getTrialId());
        ensureAccess(trial, findTask(trial.getTaskId()), current);
        return eventMapper
                .selectList(
                        Wrappers.<StudentBehaviorEvent>lambdaQuery()
                                .eq(StudentBehaviorEvent::getSessionId, id)
                                .orderByAsc(StudentBehaviorEvent::getOccurredAt)
                                .orderByAsc(StudentBehaviorEvent::getId))
                .stream()
                .map(
                        event ->
                                ClassroomEventVO.builder()
                                        .id(event.getId())
                                        .sessionId(event.getSessionId())
                                        .studentNo(event.getStudentNo())
                                        .behavior(event.getBehavior())
                                        .occurredAt(event.getOccurredAt())
                                        .payload(parsePayload(event.getPayloadJson()))
                                        .build())
                .toList();
    }

    @Override
    @Transactional
    public ClassroomSessionVO end(Long id, LoginUser current) {
        ClassroomSession session = findSession(id);
        Trial trial = findTrial(session.getTrialId());
        ensureAccess(trial, findTask(trial.getTaskId()), current);
        if (session.getEndedAt() == null) {
            session.setEndedAt(LocalDateTime.now());
            sessionMapper.updateById(session);
        }
        attachClassroomBehaviorSummary(id);
        eventPublisher.publishEvent(new ClassroomEndedEvent(id));
        return toVO(session);
    }

    @Override
    public ClassroomSession sessionForWebSocket(Long id, LoginUser current) {
        ClassroomSession session = findSession(id);
        Trial trial = findTrial(session.getTrialId());
        ensureAccess(trial, findTask(trial.getTaskId()), current);
        return session;
    }

    @Override
    public ClassroomEventVO recordEvent(
            Long sessionId, int studentNo, String behavior, String payloadJson) {
        if (!isActive(sessionId)) {
            return null;
        }
        StudentBehaviorEvent event = new StudentBehaviorEvent();
        event.setSessionId(sessionId);
        event.setStudentNo(studentNo);
        event.setBehavior(behavior);
        event.setPayloadJson(payloadJson);
        LocalDateTime occurredAt = LocalDateTime.now();
        event.setOccurredAt(occurredAt);
        eventMapper.insert(event);
        ClassroomEventVO view =
                ClassroomEventVO.builder()
                        .id(event.getId())
                        .sessionId(sessionId)
                        .studentNo(studentNo)
                        .behavior(behavior)
                        .occurredAt(occurredAt)
                        .payload(parsePayload(payloadJson))
                        .build();
        // 供 demo-kafka profile 的 Kafka 发布器监听；默认 profile 无监听者，不影响原有链路
        eventPublisher.publishEvent(new ClassroomEventRecordedEvent(view));
        return view;
    }

    @Override
    public boolean isActive(Long sessionId) {
        ClassroomSession session = sessionId == null ? null : sessionMapper.selectById(sessionId);
        return session != null && session.getEndedAt() == null;
    }

    @Override
    public void finish(Long sessionId) {
        sessionMapper.update(
                null,
                Wrappers.<ClassroomSession>lambdaUpdate()
                        .eq(ClassroomSession::getId, sessionId)
                        .isNull(ClassroomSession::getEndedAt)
                        .set(ClassroomSession::getEndedAt, LocalDateTime.now()));
        attachClassroomBehaviorSummary(sessionId);
        eventPublisher.publishEvent(new ClassroomEndedEvent(sessionId));
    }

    /**
     * 把虚拟课堂行为事件汇总写入试讲报告的 media_analysis_json.classroomBehavior
     *
     * <p>聚合该试讲下全部课堂会话的学生行为（专注/走神/举手/提问/小声说话），便于报告页展示课堂表现。 重复结束时覆盖同一 key，保持幂等。
     */
    private void attachClassroomBehaviorSummary(Long sessionId) {
        try {
            ClassroomSession session = sessionMapper.selectById(sessionId);
            if (session == null) {
                return;
            }
            Long trialId = session.getTrialId();
            List<ClassroomSession> sessions =
                    sessionMapper.selectList(
                            Wrappers.<ClassroomSession>lambdaQuery()
                                    .eq(ClassroomSession::getTrialId, trialId));
            List<Long> sessionIds = sessions.stream().map(ClassroomSession::getId).toList();
            Map<String, Integer> counts = new LinkedHashMap<>();
            int total = 0;
            if (!sessionIds.isEmpty()) {
                List<StudentBehaviorEvent> events =
                        eventMapper.selectList(
                                Wrappers.<StudentBehaviorEvent>lambdaQuery()
                                        .in(StudentBehaviorEvent::getSessionId, sessionIds));
                total = events.size();
                for (StudentBehaviorEvent event : events) {
                    if (StringUtils.hasText(event.getBehavior())) {
                        counts.merge(event.getBehavior(), 1, Integer::sum);
                    }
                }
            }
            int focus = counts.getOrDefault("FOCUS", 0);
            int raiseHand = counts.getOrDefault("RAISE_HAND", 0);
            int ask = counts.getOrDefault("ASK", 0);
            int distract = counts.getOrDefault("DISTRACT", 0);
            int whisper = counts.getOrDefault("WHISPER", 0);
            Map<String, Object> summary = new LinkedHashMap<>();
            summary.put("sessionCount", sessions.size());
            summary.put("eventCount", total);
            summary.put("focusCount", focus);
            summary.put("focusRate", total == 0 ? 0.0 : Math.round(focus * 1000.0 / total) / 10.0);
            summary.put("interactionCount", raiseHand + ask);
            summary.put("distractCount", distract);
            summary.put("whisperCount", whisper);
            summary.put("behaviorCounts", counts);

            EvaluationReport report =
                    reportMapper.selectOne(
                            Wrappers.<EvaluationReport>lambdaQuery()
                                    .eq(EvaluationReport::getTrialId, trialId));
            if (report == null) {
                return;
            }
            JsonNode analysis;
            try {
                analysis =
                        StringUtils.hasText(report.getMediaAnalysisJson())
                                ? objectMapper.readTree(report.getMediaAnalysisJson())
                                : objectMapper.createObjectNode();
            } catch (Exception e) {
                analysis = objectMapper.createObjectNode();
            }
            ObjectNode objectNode =
                    analysis instanceof ObjectNode node ? node : objectMapper.createObjectNode();
            objectNode.set("classroomBehavior", objectMapper.valueToTree(summary));
            report.setMediaAnalysisJson(objectMapper.writeValueAsString(objectNode));
            reportMapper.updateById(report);
        } catch (Exception e) {
            log.warn("虚拟课堂行为汇总写入报告失败: sessionId={}, error={}", sessionId, e.getMessage());
        }
    }

    private ClassroomSessionVO toVO(ClassroomSession session) {
        Trial trial = trialMapper.selectById(session.getTrialId());
        Task task = trial == null ? null : taskMapper.selectById(trial.getTaskId());
        SysUser student = trial == null ? null : userMapper.selectById(trial.getStudentId());
        Long eventCount =
                eventMapper.selectCount(
                        Wrappers.<StudentBehaviorEvent>lambdaQuery()
                                .eq(StudentBehaviorEvent::getSessionId, session.getId()));
        return ClassroomSessionVO.builder()
                .id(session.getId())
                .trialId(session.getTrialId())
                .taskId(task == null ? null : task.getId())
                .taskTitle(task == null ? null : task.getTitle())
                .studentId(trial == null ? null : trial.getStudentId())
                .studentName(studentName(student))
                .studentCount(session.getStudentCount())
                .mode(session.getMode())
                .status(session.getEndedAt() == null ? "RUNNING" : "ENDED")
                .startedAt(session.getStartedAt())
                .endedAt(session.getEndedAt())
                .eventCount(eventCount)
                .build();
    }

    private JsonNode parsePayload(String json) {
        if (!StringUtils.hasText(json)) {
            return null;
        }
        try {
            return objectMapper.readTree(json);
        } catch (Exception e) {
            return null;
        }
    }

    private void validateMode(String mode) {
        List<DictItemVO> items = dictService.listItems("teach_mode");
        boolean valid = items.stream().anyMatch(item -> item.getValue().equals(mode.trim()));
        if (!valid) {
            throw new BizException(ResultCode.BAD_REQUEST, "课堂模式取值不合法：" + mode);
        }
    }

    private void ensureAccess(Trial trial, Task task, LoginUser current) {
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
        throw new BizException(ResultCode.FORBIDDEN, "无权访问该虚拟课堂");
    }

    private ClassroomSession findSession(Long id) {
        ClassroomSession session = id == null ? null : sessionMapper.selectById(id);
        if (session == null) {
            throw new BizException(ResultCode.NOT_FOUND, "虚拟课堂不存在");
        }
        return session;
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

    private String studentName(SysUser user) {
        if (user == null) {
            return null;
        }
        return StringUtils.hasText(user.getRealName()) ? user.getRealName() : user.getUsername();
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
