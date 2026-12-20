package com.example.evaluationservice.config;

import com.example.common.storage.StorageService;
import com.example.module.evaluate.support.MediaFileLocator;
import java.util.concurrent.Executor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 评测服务运行时适配
 *
 * <p>复用单体的存储与评测器实现，但这里只提供评测需要的适配 Bean，不引入 trial 模块。
 */
@Configuration
public class EvaluationServiceConfiguration {

    /** 评测模块只依赖 {@link MediaFileLocator}，不反向依赖 trial 模块 */
    @Bean
    public MediaFileLocator mediaFileLocator(StorageService storageService) {
        return storageService::locate;
    }

    /**
     * 存储包中的 MediaTranscodeService 需要该线程池 Bean；评测服务只读取文件，不会触发转码，
     * 因此使用直接执行器即可满足依赖装配，避免为无用的转码再维护一套线程池配置。
     */
    @Bean("mediaTranscodeExecutor")
    public Executor mediaTranscodeExecutor() {
        return Runnable::run;
    }
}
