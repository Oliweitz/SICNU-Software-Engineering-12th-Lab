package com.example.module.review.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.common.BizException;
import com.example.common.PageResult;
import com.example.common.ResultCode;
import com.example.common.enums.Role;
import com.example.module.clazz.entity.Clazz;
import com.example.module.clazz.mapper.ClazzMapper;
import com.example.module.review.dto.ReviewCreateRequest;
import com.example.module.review.dto.ReviewQuery;
import com.example.module.review.dto.ReviewVO;
import com.example.module.review.entity.Review;
import com.example.module.review.mapper.ReviewMapper;
import com.example.module.review.service.ReviewService;
import com.example.module.task.entity.Task;
import com.example.module.task.mapper.TaskMapper;
import com.example.module.trial.entity.Trial;
import com.example.module.trial.mapper.TrialMapper;
import com.example.module.user.entity.SysUser;
import com.example.module.user.mapper.UserMapper;
import com.example.security.LoginUser;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/** 教师批阅实现 */
@Service
@RequiredArgsConstructor
public class ReviewServiceImpl implements ReviewService {

    private final ReviewMapper reviewMapper;

    private final TrialMapper trialMapper;

    private final TaskMapper taskMapper;

    private final ClazzMapper clazzMapper;

    private final UserMapper userMapper;

    @Override
    @Transactional
    public ReviewVO create(ReviewCreateRequest request, LoginUser current) {
        Trial trial = findTrial(request.getTrialId());
        Task task = findTask(trial.getTaskId());
        ensureVisible(trial, task, current);

        Review review =
                reviewMapper.selectOne(
                        Wrappers.<Review>lambdaQuery()
                                .eq(Review::getTrialId, trial.getId())
                                .eq(Review::getTeacherId, current.getId()));
        if (review == null) {
            review = new Review();
            review.setTrialId(trial.getId());
            review.setTeacherId(current.getId());
        }
        review.setScore(request.getScore().setScale(1, RoundingMode.HALF_UP));
        review.setComment(
                StringUtils.hasText(request.getComment()) ? request.getComment().trim() : null);
        if (review.getId() == null) {
            reviewMapper.insert(review);
        } else {
            reviewMapper.updateById(review);
        }
        return toVO(review, trial, task, userMapper.selectById(current.getId()));
    }

    @Override
    public PageResult<ReviewVO> page(ReviewQuery query, LoginUser current) {
        LambdaQueryWrapper<Review> wrapper = Wrappers.lambdaQuery();
        if (query.getTrialId() != null) {
            Trial trial = findTrial(query.getTrialId());
            Task task = findTask(trial.getTaskId());
            ensureVisible(trial, task, current);
            wrapper.eq(Review::getTrialId, query.getTrialId());
        } else {
            List<Long> visibleTrialIds = visibleTrialIds(current);
            if (visibleTrialIds != null) {
                if (visibleTrialIds.isEmpty()) {
                    return new PageResult<>(0, List.of());
                }
                wrapper.in(Review::getTrialId, visibleTrialIds);
            }
            if (query.getTaskId() != null) {
                List<Long> taskTrialIds =
                        trialMapper
                                .selectList(
                                        Wrappers.<Trial>lambdaQuery()
                                                .eq(Trial::getTaskId, query.getTaskId()))
                                .stream()
                                .map(Trial::getId)
                                .toList();
                if (taskTrialIds.isEmpty()) {
                    return new PageResult<>(0, List.of());
                }
                wrapper.in(Review::getTrialId, taskTrialIds);
            }
        }
        wrapper.orderByDesc(Review::getId);

        Page<Review> page =
                reviewMapper.selectPage(
                        new Page<>(query.getPageNum(), query.getPageSize()), wrapper);
        return new PageResult<>(page.getTotal(), enrich(page.getRecords()));
    }

    private List<ReviewVO> enrich(List<Review> reviews) {
        if (reviews.isEmpty()) {
            return List.of();
        }
        Map<Long, Trial> trials =
                trialMapper
                        .selectBatchIds(
                                reviews.stream().map(Review::getTrialId).distinct().toList())
                        .stream()
                        .collect(Collectors.toMap(Trial::getId, Function.identity()));
        Map<Long, Task> tasks =
                taskMapper
                        .selectBatchIds(
                                trials.values().stream().map(Trial::getTaskId).distinct().toList())
                        .stream()
                        .collect(Collectors.toMap(Task::getId, Function.identity()));
        Map<Long, SysUser> users =
                userMapper
                        .selectBatchIds(
                                reviews.stream()
                                        .flatMap(
                                                review ->
                                                        java.util.stream.Stream.of(
                                                                review.getTeacherId(),
                                                                trials.containsKey(
                                                                                review.getTrialId())
                                                                        ? trials.get(
                                                                                        review
                                                                                                .getTrialId())
                                                                                .getStudentId()
                                                                        : null))
                                        .filter(Objects::nonNull)
                                        .distinct()
                                        .toList())
                        .stream()
                        .collect(Collectors.toMap(SysUser::getId, Function.identity()));
        return reviews.stream()
                .map(
                        review -> {
                            Trial trial = trials.get(review.getTrialId());
                            Task task = trial == null ? null : tasks.get(trial.getTaskId());
                            return toVO(
                                    review,
                                    trial,
                                    task,
                                    users.get(review.getTeacherId()),
                                    trial == null ? null : users.get(trial.getStudentId()));
                        })
                .toList();
    }

    private ReviewVO toVO(Review review, Trial trial, Task task, SysUser teacher) {
        return toVO(
                review,
                trial,
                task,
                teacher,
                trial == null ? null : userMapper.selectById(trial.getStudentId()));
    }

    private ReviewVO toVO(Review review, Trial trial, Task task, SysUser teacher, SysUser student) {
        return ReviewVO.builder()
                .id(review.getId())
                .trialId(review.getTrialId())
                .taskId(task == null ? null : task.getId())
                .taskTitle(task == null ? null : task.getTitle())
                .studentId(trial == null ? null : trial.getStudentId())
                .studentName(studentName(student))
                .teacherId(review.getTeacherId())
                .teacherName(studentName(teacher))
                .score(review.getScore())
                .comment(review.getComment())
                .createdAt(review.getCreatedAt())
                .build();
    }

    private String studentName(SysUser user) {
        if (user == null) {
            return null;
        }
        return StringUtils.hasText(user.getRealName()) ? user.getRealName() : user.getUsername();
    }

    private List<Long> visibleTrialIds(LoginUser current) {
        if (isAdmin(current)) {
            return null;
        }
        if (isTeacher(current)) {
            List<Long> taskIds = visibleTaskIds(current.getId());
            if (taskIds.isEmpty()) {
                return List.of();
            }
            return trialMapper
                    .selectList(Wrappers.<Trial>lambdaQuery().in(Trial::getTaskId, taskIds))
                    .stream()
                    .map(Trial::getId)
                    .toList();
        }
        return trialMapper
                .selectList(Wrappers.<Trial>lambdaQuery().eq(Trial::getStudentId, current.getId()))
                .stream()
                .map(Trial::getId)
                .toList();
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
        throw new BizException(ResultCode.FORBIDDEN, "无权查看或批阅该试讲");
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
}
