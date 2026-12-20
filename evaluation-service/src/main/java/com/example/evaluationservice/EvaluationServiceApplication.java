package com.example.evaluationservice;

import java.util.TimeZone;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 独立评测服务启动类（微服务拆分阶段 1）
 *
 * <p>只扫描评测算法及其运行时依赖（ASR、存储、姿态客户端），不加载登录、MyBatis、日志中心等单体模块， 也不连接业务数据库。HTTP 契约见 docs/微服务拆分方案.md §3.2。
 */
@SpringBootApplication(
        scanBasePackages = {
            "com.example.evaluationservice",
            "com.example.module.evaluate",
            "com.example.module.asr.client",
            "com.example.module.asr.config",
            "com.example.common.storage"
        })
public class EvaluationServiceApplication {

    public static void main(String[] args) {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"));
        SpringApplication.run(EvaluationServiceApplication.class, args);
    }
}
