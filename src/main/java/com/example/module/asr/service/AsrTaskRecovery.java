package com.example.module.asr.service;

import com.example.module.asr.entity.AsrTask;
import com.example.module.asr.mapper.AsrTaskMapper;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** 应用重启后恢复未完成 ASR 任务；已保存转写的任务只补做报告刷新。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AsrTaskRecovery {

    private final AsrTaskMapper asrTaskMapper;

    private final AsrTaskDispatcher dispatcher;

    @EventListener(ApplicationReadyEvent.class)
    public void recover() {
        try {
            List<AsrTask> tasks = asrTaskMapper.findRecoverable();
            for (AsrTask task : tasks) {
                if (AsrTask.RUNNING.equals(task.getStatus())
                        && asrTaskMapper.resetForRecovery(task.getId()) == 0) {
                    continue;
                }
                dispatcher.dispatch(task.getId());
            }
            if (!tasks.isEmpty()) {
                log.info("已恢复 {} 个未完成 ASR 任务", tasks.size());
            }
        } catch (RuntimeException e) {
            // 老库尚未执行 V22 或数据库暂时不可用时不阻断整个应用启动。
            log.warn("ASR 任务恢复暂不可用，请确认已执行 V22 迁移：{}", e.getMessage());
        }
    }
}
