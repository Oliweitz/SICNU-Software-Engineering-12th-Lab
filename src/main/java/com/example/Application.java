package com.example;

import java.util.TimeZone;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 师范专业 AI 试讲台系统 —— 启动类
 *
 * <p>包结构约定（详见 docs/技术方案.md 第 4 节）：
 *
 * <ul>
 *   <li>common/ 统一响应、异常、常量等横切组件
 *   <li>config/ Spring 配置类（Security、WebSocket、MyBatis-Plus、CORS）
 *   <li>security/ JWT 工具、认证过滤器、登录用户上下文
 *   <li>module/ 按业务域分包：user / clazz / task / trial / evaluate / report / review / resource / stats
 * </ul>
 */
@MapperScan("com.example.module.**.mapper")
@SpringBootApplication
@EnableScheduling
public class Application {

    public static void main(String[] args) {
        // 业务时间统一按 Asia/Shanghai 计算：spring.jackson.time-zone 只影响序列化，
        // 不会改变 LocalDateTime.now() 使用的 JVM 默认时区
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"));
        SpringApplication.run(Application.class, args);
    }
}
