package com.example.module.asr.service;

import com.example.module.asr.entity.AsrTask;
import com.example.module.asr.mapper.AsrTaskMapper;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** ASR 任务状态机测试用的手写内存 Mapper，只实现测试会触发的数据操作。 */
final class InMemoryAsrTaskMapper implements InvocationHandler {

    private final Map<Long, AsrTask> rows = new LinkedHashMap<>();

    private long nextId = 1;

    AsrTaskMapper proxy() {
        return (AsrTaskMapper)
                Proxy.newProxyInstance(
                        AsrTaskMapper.class.getClassLoader(),
                        new Class<?>[] {AsrTaskMapper.class},
                        this);
    }

    void put(AsrTask task) {
        if (task.getId() == null) {
            task.setId(nextId++);
        }
        rows.put(task.getId(), task);
        nextId = Math.max(nextId, task.getId() + 1);
    }

    AsrTask get(Long id) {
        return rows.get(id);
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) {
        return switch (method.getName()) {
            case "insert" -> {
                AsrTask task = (AsrTask) args[0];
                put(task);
                if (task.getCreatedAt() == null) task.setCreatedAt(LocalDateTime.now());
                yield 1;
            }
            case "selectById" -> rows.get((Long) args[0]);
            case "findByTrialAndAudio" ->
                    rows.values().stream()
                            .filter(
                                    task ->
                                            Objects.equals(task.getTrialId(), args[0])
                                                    && Objects.equals(task.getAudioPath(), args[1]))
                            .max(Comparator.comparing(AsrTask::getId))
                            .orElse(null);
            case "findRecoverable" ->
                    rows.values().stream()
                            .filter(
                                    task ->
                                            AsrTask.PENDING.equals(task.getStatus())
                                                    || AsrTask.RUNNING.equals(task.getStatus()))
                            .sorted(Comparator.comparing(AsrTask::getId))
                            .toList();
            case "claim" -> claim((Long) args[0]);
            case "retry" -> retry((Long) args[0]);
            case "resetForRecovery" -> resetForRecovery((Long) args[0]);
            case "saveTranscript" -> saveTranscript(args);
            case "markSucceeded" -> markSucceeded((Long) args[0]);
            case "markFailed" -> markFailed((Long) args[0], (String) args[1]);
            case "toString" -> "InMemoryAsrTaskMapper";
            case "hashCode" -> System.identityHashCode(proxy);
            case "equals" -> proxy == args[0];
            default ->
                    throw new UnsupportedOperationException("测试未实现 Mapper 方法：" + method.getName());
        };
    }

    private int claim(Long id) {
        AsrTask task = rows.get(id);
        if (task == null || !AsrTask.PENDING.equals(task.getStatus())) return 0;
        task.setStatus(AsrTask.RUNNING);
        task.setAttempts((task.getAttempts() == null ? 0 : task.getAttempts()) + 1);
        task.setStartedAt(LocalDateTime.now());
        task.setFinishedAt(null);
        task.setErrorMessage(null);
        return 1;
    }

    private int retry(Long id) {
        AsrTask task = rows.get(id);
        if (task == null || !AsrTask.FAILED.equals(task.getStatus())) return 0;
        resetPending(task);
        return 1;
    }

    private int resetForRecovery(Long id) {
        AsrTask task = rows.get(id);
        if (task == null || !AsrTask.RUNNING.equals(task.getStatus())) return 0;
        resetPending(task);
        return 1;
    }

    private static void resetPending(AsrTask task) {
        task.setStatus(AsrTask.PENDING);
        task.setReportRefreshed(false);
        task.setStartedAt(null);
        task.setFinishedAt(null);
        task.setErrorMessage(null);
    }

    private int saveTranscript(Object[] args) {
        AsrTask task = rows.get((Long) args[0]);
        if (task == null || !AsrTask.RUNNING.equals(task.getStatus())) return 0;
        task.setTranscriptText((String) args[1]);
        task.setAudioSeconds((Double) args[2]);
        task.setInferenceSeconds((Double) args[3]);
        task.setLanguage((String) args[4]);
        return 1;
    }

    private int markSucceeded(Long id) {
        AsrTask task = rows.get(id);
        if (task == null || !AsrTask.RUNNING.equals(task.getStatus())) return 0;
        task.setStatus(AsrTask.SUCCEEDED);
        task.setReportRefreshed(true);
        task.setErrorMessage(null);
        task.setFinishedAt(LocalDateTime.now());
        return 1;
    }

    private int markFailed(Long id, String error) {
        AsrTask task = rows.get(id);
        if (task == null || !List.of(AsrTask.PENDING, AsrTask.RUNNING).contains(task.getStatus()))
            return 0;
        task.setStatus(AsrTask.FAILED);
        task.setReportRefreshed(false);
        task.setErrorMessage(error);
        task.setFinishedAt(LocalDateTime.now());
        return 1;
    }
}
