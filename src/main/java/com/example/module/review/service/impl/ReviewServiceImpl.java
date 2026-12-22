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
import com.example.module.review.dto.ReviewAudioFile;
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
import com.example.module.trial.service.MediaStorageService;
import com.example.module.user.entity.SysUser;
import com.example.module.user.mapper.UserMapper;
import com.example.security.LoginUser;
import java.math.RoundingMode;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

/** 教师批阅实现 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReviewServiceImpl implements ReviewService {

    /*
     * 代码导读（教师语音点评）：
     * - 页面入口：Reviews.vue 上传/播放；ReportDetail.vue 回放；接口在 ReviewController；
     * - 权限：Controller 管 review:manage；本类 ensureVisible 管试讲可见性，上传还要求教师本人或管理员；
     * - 上传路径：media/review/{reviewId}/...，数据库 review.audio_path 只存相对路径；
     * - 文件与数据库一致性：更新失败删新文件；事务提交后删旧文件，事务回滚删新文件；
     * - 播放走 MediaStreamWriter 的 Range 输出；前端因需要 Authorization 头，先取 Blob 再播放。
     */
    /** 语音点评单文件上限：20MB（前端同口径预校验） */
    private static final long REVIEW_AUDIO_MAX_BYTES = 20L * 1024 * 1024;

    private final ReviewMapper reviewMapper;

    private final TrialMapper trialMapper;

    private final TaskMapper taskMapper;

    private final ClazzMapper clazzMapper;

    private final UserMapper userMapper;

    private final MediaStorageService mediaStorageService;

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
            Review created = new Review();
            created.setTrialId(trial.getId());
            created.setTeacherId(current.getId());
            applyScoreComment(created, request);
            try {
                reviewMapper.insert(created);
                review = created;
            } catch (DuplicateKeyException e) {
                // 并发提交：唯一键 (trial_id, teacher_id) 拦住第二次插入，回退为覆盖更新
                review =
                        reviewMapper.selectOne(
                                Wrappers.<Review>lambdaQuery()
                                        .eq(Review::getTrialId, trial.getId())
                                        .eq(Review::getTeacherId, current.getId()));
                if (review == null) {
                    throw e;
                }
                applyScoreComment(review, request);
                reviewMapper.updateById(review);
            }
        } else {
            applyScoreComment(review, request);
            reviewMapper.updateById(review);
        }
        return toVo(review, trial, task, userMapper.selectById(current.getId()));
    }

    private void applyScoreComment(Review review, ReviewCreateRequest request) {
        review.setScore(request.getScore().setScale(1, RoundingMode.HALF_UP));
        review.setComment(
                StringUtils.hasText(request.getComment()) ? request.getComment().trim() : null);
        // 板书字迹：可空，留空即视为本次不评（与 comment 一样走 MyBatis-Plus 默认非空更新策略）
        review.setBoardScore(
                request.getBoardScore() == null
                        ? null
                        : request.getBoardScore().setScale(1, RoundingMode.HALF_UP));
        review.setBoardComment(
                StringUtils.hasText(request.getBoardComment())
                        ? request.getBoardComment().trim()
                        : null);
    }

    @Override
    @Transactional
    public ReviewVO uploadAudio(Long reviewId, MultipartFile file, LoginUser current) {
        Review review = findReview(reviewId);
        if (!isAdmin(current) && !Objects.equals(review.getTeacherId(), current.getId())) {
            throw new BizException(ResultCode.FORBIDDEN, "只能为自己的批阅上传语音点评");
        }
        if (file == null || file.isEmpty()) {
            throw new BizException(ResultCode.BAD_REQUEST, "上传文件为空");
        }
        if (file.getSize() > REVIEW_AUDIO_MAX_BYTES) {
            // 语音点评是「一段话」，20MB 足够；接口级硬限制，避免依赖全局 multipart 上限
            throw new BizException(ResultCode.BAD_REQUEST, "语音点评音频不能超过 20MB");
        }
        MediaStorageService.StoredFile stored =
                mediaStorageService.storeTo(file, "media/review/" + review.getId(), "audio");
        String previous = review.getAudioPath();
        review.setAudioPath(stored.relativePath());
        try {
            reviewMapper.updateById(review);
        } catch (RuntimeException e) {
            deleteQuietly(stored.relativePath());
            throw e;
        }
        registerUploadCleanup(previous, stored.relativePath());

        Trial trial = findTrial(review.getTrialId());
        Task task = findTask(trial.getTaskId());
        return toVo(review, trial, task, userMapper.selectById(review.getTeacherId()));
    }

    /** 上传文件与事务一致：提交后才删除旧文件；事务回滚则清理新文件 */
    private void registerUploadCleanup(String previous, String storedPath) {
        boolean deletePrevious = StringUtils.hasText(previous) && !previous.equals(storedPath);
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            if (deletePrevious) {
                deleteQuietly(previous);
            }
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCompletion(int status) {
                        if (status == TransactionSynchronization.STATUS_COMMITTED) {
                            if (deletePrevious) {
                                deleteQuietly(previous);
                            }
                        } else {
                            deleteQuietly(storedPath);
                        }
                    }
                });
    }

    private void deleteQuietly(String relativePath) {
        try {
            mediaStorageService.delete(relativePath);
        } catch (Exception e) {
            log.warn("清理语音点评文件失败: path={}", relativePath, e);
        }
    }

    @Override
    public ReviewAudioFile loadAudio(Long reviewId, LoginUser current) {
        Review review = findReview(reviewId);
        Trial trial = findTrial(review.getTrialId());
        Task task = findTask(trial.getTaskId());
        ensureVisible(trial, task, current);
        if (!StringUtils.hasText(review.getAudioPath())) {
            throw new BizException(ResultCode.NOT_FOUND, "该批阅没有语音点评");
        }
        Path path = mediaStorageService.resolve(review.getAudioPath());
        if (!java.nio.file.Files.isRegularFile(path)) {
            throw new BizException(ResultCode.NOT_FOUND, "语音点评文件已丢失");
        }
        String extension = MediaStorageService.extensionOf(review.getAudioPath());
        return new ReviewAudioFile(
                path,
                MediaStorageService.contentTypeOf(extension),
                "review-" + review.getId() + "." + extension);
    }

    private Review findReview(Long id) {
        Review review = id == null ? null : reviewMapper.selectById(id);
        if (review == null) {
            throw new BizException(ResultCode.NOT_FOUND, "批阅记录不存在");
        }
        return review;
    }

    @Override
    public PageResult<ReviewVO> pageReviews(ReviewQuery query, LoginUser current) {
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
                            return toVo(
                                    review,
                                    trial,
                                    task,
                                    users.get(review.getTeacherId()),
                                    trial == null ? null : users.get(trial.getStudentId()));
                        })
                .toList();
    }

    private ReviewVO toVo(Review review, Trial trial, Task task, SysUser teacher) {
        return toVo(
                review,
                trial,
                task,
                teacher,
                trial == null ? null : userMapper.selectById(trial.getStudentId()));
    }

    private ReviewVO toVo(Review review, Trial trial, Task task, SysUser teacher, SysUser student) {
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
                .boardScore(review.getBoardScore())
                .boardComment(review.getBoardComment())
                .hasAudio(StringUtils.hasText(review.getAudioPath()))
                .audioUrl(
                        StringUtils.hasText(review.getAudioPath())
                                ? "/api/v1/reviews/" + review.getId() + "/audio"
                                : null)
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
