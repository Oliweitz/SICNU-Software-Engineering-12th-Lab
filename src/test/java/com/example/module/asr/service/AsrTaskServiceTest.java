package com.example.module.asr.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.common.BizException;
import com.example.common.ResultCode;
import com.example.module.asr.config.AsrProperties;
import com.example.module.asr.dto.AsrTaskVO;
import com.example.module.asr.entity.AsrTask;
import com.example.module.clazz.entity.Clazz;
import com.example.module.clazz.mapper.ClazzMapper;
import com.example.module.task.entity.Task;
import com.example.module.task.mapper.TaskMapper;
import com.example.module.trial.entity.Trial;
import com.example.module.trial.mapper.TrialMapper;
import com.example.security.LoginUser;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AsrTaskServiceTest {

    private InMemoryAsrTaskMapper store;
    private Trial trial;
    private AtomicInteger dispatches;
    private AsrTaskService service;
    private LoginUser student;

    @BeforeEach
    void setUp() {
        store = new InMemoryAsrTaskMapper();
        trial = new Trial();
        trial.setId(10L);
        trial.setTaskId(30L);
        trial.setStudentId(20L);
        trial.setAudioPath("trial-media/2026-12/demo.wav");
        student = LoginUser.builder().id(20L).roles(List.of("STUDENT")).build();
        dispatches = new AtomicInteger();
        Executor collectingExecutor = command -> dispatches.incrementAndGet();
        AsrTaskDispatcher dispatcher =
                new AsrTaskDispatcher(store.proxy(), null, collectingExecutor);
        service =
                new AsrTaskService(
                        store.proxy(),
                        stubTrialMapper(),
                        stubTaskMapper(),
                        stubClazzMapper(),
                        new AsrProperties(),
                        dispatcher);
    }

    @Test
    @DisplayName("首次创建会投递；相同音频的 PENDING 任务重复点击不会重复投递")
    void createsOnceAndReusesPendingTask() {
        AsrTaskVO created = service.start(trial.getId(), student);
        AsrTaskVO repeated = service.start(trial.getId(), student);

        assertEquals(AsrTask.PENDING, created.status());
        assertEquals(created.id(), repeated.id());
        assertEquals(1, dispatches.get());
        assertEquals(student.getId(), store.get(created.id()).getUserId());
    }

    @Test
    @DisplayName("FAILED 重试保留已识别文本，清空错误并重新投递")
    void retriesFailedTask() {
        AsrTask failed =
                AsrTask.builder()
                        .id(8L)
                        .trialId(trial.getId())
                        .userId(student.getId())
                        .audioPath(trial.getAudioPath())
                        .status(AsrTask.FAILED)
                        .transcriptText("已识别文本")
                        .errorMessage("报告保存失败")
                        .reportRefreshed(false)
                        .attempts(1)
                        .build();
        store.put(failed);

        AsrTaskVO retried = service.start(trial.getId(), student);

        assertEquals(AsrTask.PENDING, retried.status());
        assertEquals("已识别文本", store.get(8L).getTranscriptText());
        assertEquals(null, store.get(8L).getErrorMessage());
        assertEquals(1, dispatches.get());
    }

    @Test
    @DisplayName("任务发布教师可以查看 ASR 状态，但不能替学生发起识别")
    void teacherCanReadButCannotStart() {
        AsrTask existing =
                AsrTask.builder()
                        .id(9L)
                        .trialId(trial.getId())
                        .userId(student.getId())
                        .audioPath(trial.getAudioPath())
                        .status(AsrTask.SUCCEEDED)
                        .reportRefreshed(true)
                        .attempts(1)
                        .build();
        store.put(existing);
        LoginUser teacher = LoginUser.builder().id(40L).roles(List.of("TEACHER")).build();

        assertEquals(9L, service.get(trial.getId(), teacher).id());
        BizException error =
                assertThrows(BizException.class, () -> service.start(trial.getId(), teacher));
        assertEquals(ResultCode.FORBIDDEN, error.getResultCode());
        assertEquals(0, dispatches.get());
    }

    @Test
    @DisplayName("线程池拒绝时不回退 Web 线程，任务落 FAILED 并允许之后重试")
    void rejectedTaskIsMarkedFailed() {
        AsrTask pending =
                AsrTask.builder()
                        .id(11L)
                        .trialId(trial.getId())
                        .audioPath(trial.getAudioPath())
                        .status(AsrTask.PENDING)
                        .attempts(0)
                        .build();
        store.put(pending);
        AsrTaskDispatcher rejectedDispatcher =
                new AsrTaskDispatcher(
                        store.proxy(),
                        null,
                        command -> {
                            throw new java.util.concurrent.RejectedExecutionException("full");
                        });

        rejectedDispatcher.dispatch(11L);

        assertEquals(AsrTask.FAILED, pending.getStatus());
        assertEquals(0, pending.getAttempts());
        assertTrue(pending.getErrorMessage().contains("队列已满"));
    }

    private TrialMapper stubTrialMapper() {
        return (TrialMapper)
                Proxy.newProxyInstance(
                        TrialMapper.class.getClassLoader(),
                        new Class<?>[] {TrialMapper.class},
                        (proxy, method, args) -> {
                            if (method.getName().equals("selectById")) return trial;
                            throw new UnsupportedOperationException(method.getName());
                        });
    }

    private TaskMapper stubTaskMapper() {
        Task task = new Task();
        task.setId(trial.getTaskId());
        task.setClazzId(50L);
        task.setCreatedBy(40L);
        return (TaskMapper)
                Proxy.newProxyInstance(
                        TaskMapper.class.getClassLoader(),
                        new Class<?>[] {TaskMapper.class},
                        (proxy, method, args) -> {
                            if (method.getName().equals("selectById")) return task;
                            throw new UnsupportedOperationException(method.getName());
                        });
    }

    private ClazzMapper stubClazzMapper() {
        Clazz clazz = new Clazz();
        clazz.setId(50L);
        clazz.setTeacherId(41L);
        return (ClazzMapper)
                Proxy.newProxyInstance(
                        ClazzMapper.class.getClassLoader(),
                        new Class<?>[] {ClazzMapper.class},
                        (proxy, method, args) -> {
                            if (method.getName().equals("selectById")) return clazz;
                            throw new UnsupportedOperationException(method.getName());
                        });
    }
}
