package com.example.config;

import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;
import org.slf4j.MDC;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskDecorator;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * 异步任务配置
 *
 * <p>Redis Streams 日志消费者使用独立线程池，避免落库慢查询拖慢其他异步任务。
 *
 * <p>可靠性设计：
 *
 * <ul>
 *   <li>TaskDecorator 把提交线程的 MDC（TraceId）带进异步线程，日志中心与文件日志可串联；
 *   <li>应用关闭时等待任务排空（最多 30 秒）；
 *   <li>日志队列满时回退到调用线程执行；转码与 ASR 队列满时明确拒绝并记录状态，不阻塞 Web 请求线程。
 * </ul>
 */
@Configuration
@EnableAsync
public class AsyncConfig {

    /** 日志消费者线程池（bean 名与 ReliableLogContainerConfig 的 {@code @Qualifier} 对应） */
    @Bean("logExecutor")
    public Executor logExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(500);
        executor.setThreadNamePrefix("log-writer-");
        executor.setRejectedExecutionHandler(
                (task, pool) -> {
                    // 队列满：回退到调用线程执行，绝不静默丢弃
                    new ThreadPoolExecutor.CallerRunsPolicy().rejectedExecution(task, pool);
                });
        // 异步线程默认不继承 MDC，不配这里的话异步线程里打的应用日志会丢 TraceId
        executor.setTaskDecorator(new MdcTaskDecorator());
        // 应用关闭时等待任务排空
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        executor.initialize();
        return executor;
    }

    /** 媒体转码线程池：FFmpeg 是 CPU 密集型任务，限制并发并给足排队空间 */
    @Bean("mediaTranscodeExecutor")
    public Executor mediaTranscodeExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("media-transcode-");
        executor.setTaskDecorator(new MdcTaskDecorator());
        // 转码属于可丢弃的增强任务：队列满时直接拒绝，由调用方记录日志并跳过
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        executor.initialize();
        return executor;
    }

    /** ASR 独立线程池：语音转写可能耗时数十秒，不能占用 Web 请求线程或其他异步任务线程。 队列满时由调度器把任务标为 FAILED，用户可稍后重试，绝不在调用线程同步执行。 */
    @Bean("asrExecutor")
    public Executor asrExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(50);
        executor.setThreadNamePrefix("asr-task-");
        executor.setTaskDecorator(new MdcTaskDecorator());
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        executor.initialize();
        return executor;
    }

    /** 把提交任务的 MDC 上下文（TraceId）复制到执行线程，任务结束后恢复 */
    static class MdcTaskDecorator implements TaskDecorator {

        @Override
        public Runnable decorate(Runnable task) {
            Map<String, String> context = MDC.getCopyOfContextMap();
            return () -> {
                Map<String, String> previous = MDC.getCopyOfContextMap();
                try {
                    if (context == null) {
                        MDC.clear();
                    } else {
                        MDC.setContextMap(context);
                    }
                    task.run();
                } finally {
                    if (previous == null) {
                        MDC.clear();
                    } else {
                        MDC.setContextMap(previous);
                    }
                }
            };
        }
    }
}
