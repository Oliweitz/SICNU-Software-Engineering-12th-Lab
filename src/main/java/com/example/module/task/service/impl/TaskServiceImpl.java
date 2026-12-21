package com.example.module.task.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.common.BizException;
import com.example.common.PageResult;
import com.example.common.ResultCode;
import com.example.common.enums.Role;
import com.example.module.clazz.entity.Clazz;
import com.example.module.clazz.entity.ClazzGroup;
import com.example.module.clazz.entity.ClazzGroupStudent;
import com.example.module.clazz.entity.ClazzStudent;
import com.example.module.clazz.mapper.ClazzGroupMapper;
import com.example.module.clazz.mapper.ClazzGroupStudentMapper;
import com.example.module.clazz.mapper.ClazzMapper;
import com.example.module.clazz.mapper.ClazzStudentMapper;
import com.example.module.dict.dto.DictItemVO;
import com.example.module.dict.service.DictService;
import com.example.module.evaluate.RubricValidator;
import com.example.module.task.dto.TaskQuery;
import com.example.module.task.dto.TaskSaveRequest;
import com.example.module.task.dto.TaskVO;
import com.example.module.task.entity.Task;
import com.example.module.task.mapper.TaskMapper;
import com.example.module.task.service.TaskService;
import com.example.module.task.support.TaskAudience;
import com.example.module.trial.entity.Trial;
import com.example.module.trial.mapper.TrialMapper;
import com.example.module.user.entity.SysUser;
import com.example.module.user.mapper.UserMapper;
import com.example.security.LoginUser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/** 试讲任务实现 */
@Service
@RequiredArgsConstructor
public class TaskServiceImpl implements TaskService {

    /*
     * 代码导读（任务发布与可见性）：
     * - 前端入口：Tasks.vue（发布任务、指定小组、切换班级）→ src/api/task.ts → TaskController → 本类；
     * - 学生 page()：先按班级过滤，再用 and(...) 包住“全班任务 or 本组任务”的 OR 条件；
     * - detail() 调 ensureVisible；学生分支最终落到 TaskAudience.visibleToStudent；
     * - create/update 时 validateRequest() 校验 groupId 对应的组属于同一班级；
     * - 教师分支只允许本人创建或本人负责班级的任务，管理员直通；
     * - delete() 前检查是否已有试讲，避免删除带提交记录的任务。
     */
    private static final String STATUS_PUBLISHED = "PUBLISHED";

    private static final String STATUS_CLOSED = "CLOSED";

    private final TaskMapper taskMapper;

    private final TrialMapper trialMapper;

    private final ClazzMapper clazzMapper;

    private final ClazzStudentMapper clazzStudentMapper;

    private final ClazzGroupMapper clazzGroupMapper;

    private final ClazzGroupStudentMapper clazzGroupStudentMapper;

    private final UserMapper userMapper;

    private final DictService dictService;

    private final ObjectMapper objectMapper;

    @Override
    public PageResult<TaskVO> page(TaskQuery query, LoginUser current) {
        LambdaQueryWrapper<Task> wrapper = Wrappers.lambdaQuery();
        if (StringUtils.hasText(query.getKeyword())) {
            wrapper.like(Task::getTitle, query.getKeyword().trim());
        }
        if (query.getClazzId() != null) {
            wrapper.eq(Task::getClazzId, query.getClazzId());
        }

        if (isAdmin(current)) {
            applyStatus(wrapper, query.getStatus());
        } else if (isTeacher(current)) {
            List<Long> ownedClazzIds = ownedClazzIds(current.getId());
            wrapper.and(
                    w ->
                            w.eq(Task::getCreatedBy, current.getId())
                                    .or(!ownedClazzIds.isEmpty())
                                    .in(Task::getClazzId, ownedClazzIds));
            applyStatus(wrapper, query.getStatus());
        } else {
            List<Long> joinedIds = joinedClazzIds(current.getId());
            if (joinedIds.isEmpty()) {
                return new PageResult<>(0, List.of());
            }
            wrapper.in(Task::getClazzId, joinedIds);
            // 小组任务只对本组可见；全班任务（group_id 为空）对本班所有学生可见
            Set<Long> joinedGroupIds = joinedGroupIds(current.getId());
            if (!joinedGroupIds.isEmpty()) {
                wrapper.and(
                        w -> w.isNull(Task::getGroupId).or().in(Task::getGroupId, joinedGroupIds));
            } else {
                wrapper.isNull(Task::getGroupId);
            }
            // 学生默认只看已发布任务
            applyStatus(
                    wrapper,
                    StringUtils.hasText(query.getStatus()) ? query.getStatus() : STATUS_PUBLISHED);
        }
        wrapper.orderByDesc(Task::getId);

        Page<Task> page =
                taskMapper.selectPage(new Page<>(query.getPageNum(), query.getPageSize()), wrapper);
        return new PageResult<>(page.getTotal(), enrich(page.getRecords(), current));
    }

    @Override
    public TaskVO detail(Long id, LoginUser current) {
        Task task = findTask(id);
        ensureVisible(task, current);
        return enrich(List.of(task), current).get(0);
    }

    @Override
    @Transactional
    public Long create(TaskSaveRequest request, LoginUser current) {
        Clazz clazz = findClazz(request.getClazzId());
        requireClazzManager(clazz, current);
        validateRequest(request, clazz);

        Task task = new Task();
        applyRequest(task, request);
        task.setStatus(STATUS_PUBLISHED);
        task.setCreatedBy(current.getId());
        taskMapper.insert(task);
        return task.getId();
    }

    @Override
    @Transactional
    public void update(Long id, TaskSaveRequest request, LoginUser current) {
        Task task = findTask(id);
        requireTaskManager(task, current);
        Clazz clazz = findClazz(request.getClazzId());
        requireClazzManager(clazz, current);
        validateRequest(request, clazz);

        applyRequest(task, request);
        taskMapper.updateById(task);
    }

    @Override
    @Transactional
    public void close(Long id, LoginUser current) {
        Task task = findTask(id);
        requireTaskManager(task, current);
        task.setStatus(STATUS_CLOSED);
        taskMapper.updateById(task);
    }

    @Override
    @Transactional
    public void delete(Long id, LoginUser current) {
        Task task = findTask(id);
        requireTaskManager(task, current);
        Long trials =
                trialMapper.selectCount(
                        Wrappers.<Trial>lambdaQuery().eq(Trial::getTaskId, task.getId()));
        if (trials > 0) {
            throw new BizException(ResultCode.CONFLICT, "该任务已有试讲记录，不能删除；可改为关闭任务");
        }
        taskMapper.deleteById(id);
    }

    private void applyRequest(Task task, TaskSaveRequest request) {
        task.setTitle(request.getTitle().trim());
        task.setClazzId(request.getClazzId());
        task.setGroupId(request.getGroupId());
        task.setSubject(request.getSubject().trim());
        task.setStage(request.getStage().trim());
        task.setTextbookVersion(
                StringUtils.hasText(request.getTextbookVersion())
                        ? request.getTextbookVersion().trim()
                        : null);
        task.setMode(request.getMode().trim());
        task.setDurationMinutes(request.getDurationMinutes());
        task.setDeadline(request.getDeadline());
        task.setRubricJson(request.getRubric().toString());
    }

    private void validateRequest(TaskSaveRequest request, Clazz clazz) {
        validateDict("subject", request.getSubject(), "学科");
        validateDict("stage", request.getStage(), "学段");
        validateDict("teach_mode", request.getMode(), "训练模式");
        if (StringUtils.hasText(request.getTextbookVersion())) {
            validateDict("textbook_version", request.getTextbookVersion(), "教材版本");
        }
        if (!Objects.equals(clazz.getCourse(), request.getSubject().trim())) {
            throw new BizException(
                    ResultCode.BAD_REQUEST, "任务学科必须与班级课程一致（班级课程：" + clazz.getCourse() + "）");
        }
        if (request.getGroupId() != null) {
            ClazzGroup group = clazzGroupMapper.selectById(request.getGroupId());
            if (group == null || !Objects.equals(group.getClazzId(), clazz.getId())) {
                throw new BizException(ResultCode.BAD_REQUEST, "指定的小组不属于该班级");
            }
        }
        RubricValidator.validate(request.getRubric());
    }

    private void validateDict(String dictType, String value, String label) {
        List<DictItemVO> items = dictService.listItems(dictType);
        boolean valid = items.stream().anyMatch(item -> item.getValue().equals(value.trim()));
        if (!valid) {
            throw new BizException(ResultCode.BAD_REQUEST, label + "取值不合法：" + value);
        }
    }

    private List<TaskVO> enrich(List<Task> tasks, LoginUser current) {
        if (tasks.isEmpty()) {
            return List.of();
        }
        Set<Long> clazzIds = tasks.stream().map(Task::getClazzId).collect(Collectors.toSet());
        Map<Long, Clazz> clazzes =
                clazzMapper.selectBatchIds(clazzIds).stream()
                        .collect(Collectors.toMap(Clazz::getId, Function.identity()));
        Set<Long> creatorIds = tasks.stream().map(Task::getCreatedBy).collect(Collectors.toSet());
        Map<Long, SysUser> creators =
                creatorIds.isEmpty()
                        ? Collections.emptyMap()
                        : userMapper.selectBatchIds(creatorIds).stream()
                                .collect(Collectors.toMap(SysUser::getId, Function.identity()));

        List<Long> taskIds = tasks.stream().map(Task::getId).toList();
        QueryWrapper<Trial> countWrapper = new QueryWrapper<>();
        countWrapper
                .select("task_id", "COUNT(*) AS trial_count")
                .in("task_id", taskIds)
                .groupBy("task_id");
        Map<Long, Long> trialCounts =
                trialMapper.selectMaps(countWrapper).stream()
                        .collect(
                                Collectors.toMap(
                                        row -> toLong(row.get("task_id")),
                                        row -> toLong(row.get("trial_count")),
                                        (left, right) -> left));

        Map<Long, Long> myTrials = Collections.emptyMap();
        if (!isAdmin(current) && !isTeacher(current)) {
            myTrials =
                    trialMapper
                            .selectList(
                                    Wrappers.<Trial>lambdaQuery()
                                            .eq(Trial::getStudentId, current.getId())
                                            .in(Trial::getTaskId, taskIds)
                                            .orderByDesc(Trial::getId))
                            .stream()
                            .collect(
                                    Collectors.toMap(
                                            Trial::getTaskId,
                                            Trial::getId,
                                            (latest, older) -> latest));
        }

        Map<Long, Long> finalMyTrials = myTrials;
        List<Long> groupIds =
                tasks.stream().map(Task::getGroupId).filter(Objects::nonNull).distinct().toList();
        Map<Long, String> groupNames =
                groupIds.isEmpty()
                        ? Map.of()
                        : clazzGroupMapper.selectBatchIds(groupIds).stream()
                                .collect(Collectors.toMap(ClazzGroup::getId, ClazzGroup::getName));
        return tasks.stream()
                .map(
                        task -> {
                            Clazz clazz = clazzes.get(task.getClazzId());
                            SysUser creator = creators.get(task.getCreatedBy());
                            return TaskVO.builder()
                                    .id(task.getId())
                                    .title(task.getTitle())
                                    .clazzId(task.getClazzId())
                                    .clazzName(clazz == null ? null : clazz.getName())
                                    .groupId(task.getGroupId())
                                    .groupName(
                                            task.getGroupId() == null
                                                    ? null
                                                    : groupNames.get(task.getGroupId()))
                                    .subject(task.getSubject())
                                    .stage(task.getStage())
                                    .textbookVersion(task.getTextbookVersion())
                                    .mode(task.getMode())
                                    .durationMinutes(task.getDurationMinutes())
                                    .deadline(task.getDeadline())
                                    .rubric(parseJson(task.getRubricJson()))
                                    .status(task.getStatus())
                                    .createdBy(task.getCreatedBy())
                                    .creatorName(
                                            creator == null
                                                    ? null
                                                    : StringUtils.hasText(creator.getRealName())
                                                            ? creator.getRealName()
                                                            : creator.getUsername())
                                    .createdAt(task.getCreatedAt())
                                    .myTrialId(finalMyTrials.get(task.getId()))
                                    .trialCount(trialCounts.getOrDefault(task.getId(), 0L))
                                    .build();
                        })
                .toList();
    }

    private JsonNode parseJson(String json) {
        if (!StringUtils.hasText(json)) {
            return null;
        }
        try {
            return objectMapper.readTree(json);
        } catch (Exception e) {
            return null;
        }
    }

    private void applyStatus(LambdaQueryWrapper<Task> wrapper, String status) {
        if (StringUtils.hasText(status)) {
            wrapper.eq(Task::getStatus, status.trim());
        }
    }

    private void ensureVisible(Task task, LoginUser current) {
        if (isAdmin(current)) {
            return;
        }
        if (isTeacher(current)) {
            if (Objects.equals(task.getCreatedBy(), current.getId())
                    || ownedClazzIds(current.getId()).contains(task.getClazzId())) {
                return;
            }
            throw new BizException(ResultCode.FORBIDDEN, "无权查看该任务");
        }
        if (joinedClazzIds(current.getId()).contains(task.getClazzId())) {
            // 班级可见后还要过小组这一关：小组任务只对本组学生可见
            if (TaskAudience.visibleToStudent(task.getGroupId(), joinedGroupIds(current.getId()))) {
                return;
            }
        }
        throw new BizException(ResultCode.FORBIDDEN, "无权查看该任务");
    }

    private void requireClazzManager(Clazz clazz, LoginUser current) {
        if (isAdmin(current) || Objects.equals(clazz.getTeacherId(), current.getId())) {
            return;
        }
        throw new BizException(ResultCode.FORBIDDEN, "只能在自己带的班级发布任务");
    }

    private void requireTaskManager(Task task, LoginUser current) {
        if (isAdmin(current) || Objects.equals(task.getCreatedBy(), current.getId())) {
            return;
        }
        Clazz clazz = clazzMapper.selectById(task.getClazzId());
        if (clazz != null && Objects.equals(clazz.getTeacherId(), current.getId())) {
            return;
        }
        throw new BizException(ResultCode.FORBIDDEN, "只能管理自己发布的任务");
    }

    private Task findTask(Long id) {
        Task task = id == null ? null : taskMapper.selectById(id);
        if (task == null) {
            throw new BizException(ResultCode.NOT_FOUND, "任务不存在");
        }
        return task;
    }

    private Clazz findClazz(Long id) {
        Clazz clazz = id == null ? null : clazzMapper.selectById(id);
        if (clazz == null) {
            throw new BizException(ResultCode.NOT_FOUND, "班级不存在");
        }
        return clazz;
    }

    private List<Long> ownedClazzIds(Long teacherId) {
        return clazzMapper
                .selectList(Wrappers.<Clazz>lambdaQuery().eq(Clazz::getTeacherId, teacherId))
                .stream()
                .map(Clazz::getId)
                .toList();
    }

    private List<Long> joinedClazzIds(Long studentId) {
        return clazzStudentMapper
                .selectList(
                        Wrappers.<ClazzStudent>lambdaQuery()
                                .eq(ClazzStudent::getStudentId, studentId))
                .stream()
                .map(ClazzStudent::getClazzId)
                .distinct()
                .toList();
    }

    /** 学生已加入的小组 id 集合（用于小组任务的可见性判断） */
    private Set<Long> joinedGroupIds(Long studentId) {
        return clazzGroupStudentMapper
                .selectList(
                        Wrappers.<ClazzGroupStudent>lambdaQuery()
                                .eq(ClazzGroupStudent::getStudentId, studentId))
                .stream()
                .map(ClazzGroupStudent::getGroupId)
                .collect(Collectors.toSet());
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

    private long toLong(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }
}
