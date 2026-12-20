package com.example.module.asr.service;

import com.example.common.BizException;
import com.example.common.ResultCode;
import com.example.common.enums.Role;
import com.example.module.asr.config.AsrProperties;
import com.example.module.asr.dto.AsrTaskVO;
import com.example.module.asr.entity.AsrTask;
import com.example.module.asr.mapper.AsrTaskMapper;
import com.example.module.clazz.entity.Clazz;
import com.example.module.clazz.mapper.ClazzMapper;
import com.example.module.task.entity.Task;
import com.example.module.task.mapper.TaskMapper;
import com.example.module.trial.entity.Trial;
import com.example.module.trial.mapper.TrialMapper;
import com.example.security.LoginUser;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/** ASR 任务查询、幂等创建与失败重试。 */
@Service
@RequiredArgsConstructor
public class AsrTaskService {

    private final AsrTaskMapper asrTaskMapper;

    private final TrialMapper trialMapper;

    private final TaskMapper taskMapper;

    private final ClazzMapper clazzMapper;

    private final AsrProperties asrProperties;

    private final AsrTaskDispatcher dispatcher;

    /** 本人或管理员启动；相同音频的等待/执行/成功任务直接复用，失败任务原地重试。 */
    public AsrTaskVO start(Long trialId, LoginUser current) {
        Trial trial = findTrial(trialId);
        ensureAuthenticated(current);
        ensureCanEdit(trial, current);
        if (!asrProperties.isEnabled()) {
            throw new BizException(ResultCode.BUSINESS_ERROR, "语音识别功能未启用");
        }
        if (!StringUtils.hasText(trial.getAudioPath())) {
            throw new BizException(ResultCode.BAD_REQUEST, "请先上传试讲音频");
        }

        AsrTask task = asrTaskMapper.findByTrialAndAudio(trialId, trial.getAudioPath());
        boolean needsDispatch = false;
        if (task == null) {
            task =
                    AsrTask.builder()
                            .trialId(trialId)
                            .userId(current.getId())
                            .audioPath(trial.getAudioPath())
                            .status(AsrTask.PENDING)
                            .reportRefreshed(false)
                            .attempts(0)
                            .build();
            try {
                asrTaskMapper.insert(task);
                needsDispatch = true;
            } catch (DuplicateKeyException e) {
                // 并发重复点击由唯一键收敛，读取对方已创建的任务即可。
                task = asrTaskMapper.findByTrialAndAudio(trialId, trial.getAudioPath());
                if (task == null) {
                    throw e;
                }
            }
        }

        if (AsrTask.FAILED.equals(task.getStatus())) {
            if (asrTaskMapper.retry(task.getId()) == 0) {
                return AsrTaskVO.from(asrTaskMapper.selectById(task.getId()));
            }
            task = asrTaskMapper.selectById(task.getId());
            needsDispatch = true;
        } else if (!needsDispatch) {
            // PENDING / RUNNING / SUCCEEDED 均幂等复用，避免重复点击重复占用线程池。
            return AsrTaskVO.from(task);
        }

        dispatcher.dispatch(task.getId());
        AsrTask latest = asrTaskMapper.selectById(task.getId());
        return AsrTaskVO.from(latest == null ? task : latest);
    }

    /** 本人、任务发布教师、带班教师或管理员可查看当前音频的最新任务；未创建时返回 null。 */
    public AsrTaskVO get(Long trialId, LoginUser current) {
        Trial trial = findTrial(trialId);
        ensureAuthenticated(current);
        ensureVisible(trial, current);
        if (!StringUtils.hasText(trial.getAudioPath())) {
            return null;
        }
        return AsrTaskVO.from(asrTaskMapper.findByTrialAndAudio(trialId, trial.getAudioPath()));
    }

    private Trial findTrial(Long id) {
        Trial trial = id == null ? null : trialMapper.selectById(id);
        if (trial == null) {
            throw new BizException(ResultCode.NOT_FOUND, "试讲记录不存在");
        }
        return trial;
    }

    private void ensureCanEdit(Trial trial, LoginUser current) {
        if (Objects.equals(trial.getStudentId(), current.getId()) || isAdmin(current)) {
            return;
        }
        throw new BizException(ResultCode.FORBIDDEN, "只有试讲本人或管理员可以发起语音识别");
    }

    private void ensureVisible(Trial trial, LoginUser current) {
        if (Objects.equals(trial.getStudentId(), current.getId()) || isAdmin(current)) {
            return;
        }
        if (isTeacher(current)) {
            Task task = taskMapper.selectById(trial.getTaskId());
            Clazz clazz = task == null ? null : clazzMapper.selectById(task.getClazzId());
            if (task != null
                    && (Objects.equals(task.getCreatedBy(), current.getId())
                            || clazz != null
                                    && Objects.equals(clazz.getTeacherId(), current.getId()))) {
                return;
            }
        }
        throw new BizException(ResultCode.FORBIDDEN, "无权查看该试讲的语音识别任务");
    }

    private static void ensureAuthenticated(LoginUser current) {
        if (current == null || current.getId() == null) {
            throw new BizException(ResultCode.UNAUTHORIZED, "未登录");
        }
    }

    private static boolean isAdmin(LoginUser current) {
        return current.getRoles() != null && current.getRoles().contains(Role.ADMIN.name());
    }

    private static boolean isTeacher(LoginUser current) {
        return current.getRoles() != null && current.getRoles().contains(Role.TEACHER.name());
    }
}
