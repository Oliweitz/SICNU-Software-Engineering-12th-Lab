package com.example.config;

import java.util.List;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 跨域来源配置（application.yml 的 {@code app.cors.*} 节）
 *
 * <p>Security 过滤器链（{@code SecurityConfig}）与 MVC（{@code WebConfig}）共用同一份来源白名单，
 * 避免两处口径不一致导致预检通过、实际请求被拒。
 *
 * <p>项目内其它配置类同样以 {@code @Component + @ConfigurationProperties} 注册（见 {@code AuthProperties}），
 * 由组件扫描装配，无需额外 {@code @EnableConfigurationProperties}。
 *
 * <p>默认只放行本机开发端口；局域网 / 答辩演示需在 yml 中追加 {@code http://192.168.*.*:*}。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.cors")
public class CorsProperties {

    /** 允许的来源模式（支持通配：{@code http://localhost:*} 表示任意端口） */
    private List<String> allowedOriginPatterns =
            List.of("http://localhost:*", "http://127.0.0.1:*");
}
