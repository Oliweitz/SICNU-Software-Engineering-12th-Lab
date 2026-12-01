package com.example.config;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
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
 * <p>系统日志落库使用独立线程池，避免数据库慢查询拖慢业务请求；队列满时回退到调用线程执行， 宁可短暂阻塞也不丢审计日志。
 *
 * <p>可靠性设计：
 *
 * <ul>
 *   <li>TaskDecorator 把提交线程的 MDC（TraceId）带进异步线程，日志中心与文件日志可串联；
 *   <li>应用关闭时等待队列排空（最多 30 秒），避免重启丢失审计日志；
 *   <li>队列深度、活跃线程、拒绝次数、写库失败次数全部暴露为 Micrometer 指标 （{@code sys.log.*}），可接 /actuator/metrics 或
 *       Prometheus 做容量与告警。
 * </ul>
 */
@Configuration
@EnableAsync
public class AsyncConfig {

    /** 系统日志线程池（bean 名与 {@code @Async("logExecutor")} 对应） */
    @Bean("logExecutor")
    public Executor logExecutor(MeterRegistry meterRegistry) {
        Counter rejected = meterRegistry.counter("sys.log.rejected");
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(500);
        executor.setThreadNamePrefix("log-async-");
        executor.setRejectedExecutionHandler(
                (task, pool) -> {
                    // 队列满：计数后仍回退到调用线程执行，绝不静默丢弃审计日志
                    rejected.increment();
                    new ThreadPoolExecutor.CallerRunsPolicy().rejectedExecution(task, pool);
                });
        // @Async 线程默认不继承 MDC，不配这里的话异步线程里打的应用日志会丢 TraceId
        executor.setTaskDecorator(new MdcTaskDecorator());
        // 应用关闭时等待队列排空，避免重启丢失审计日志
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        executor.initialize();

        Gauge.builder(
                        "sys.log.queue.size",
                        executor,
                        e -> e.getThreadPoolExecutor().getQueue().size())
                .description("系统日志写入队列深度")
                .register(meterRegistry);
        Gauge.builder(
                        "sys.log.active.threads",
                        executor,
                        e -> e.getThreadPoolExecutor().getActiveCount())
                .description("系统日志写入活跃线程数")
                .register(meterRegistry);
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
