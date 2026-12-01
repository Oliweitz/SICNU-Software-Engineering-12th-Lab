package com.example.module.log.support;

import java.net.InetAddress;
import java.net.UnknownHostException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 日志实例标识：多实例 / 多机部署时区分日志来源
 *
 * <p>优先取 {@code app.log.instance-id}（可由环境变量 {@code INSTANCE_ID} 注入，适合容器编排），
 * 未配置时回退为「主机名:端口」。每条审计日志都会带上该标识，管理员据此判断请求命中了哪个节点。
 */
@Component
public class LogInstanceIdProvider {

    private final String instanceId;

    public LogInstanceIdProvider(
            @Value("${app.log.instance-id:}") String configured,
            @Value("${server.port:8080}") int port) {
        this.instanceId =
                StringUtils.hasText(configured) ? configured.trim() : hostname() + ":" + port;
    }

    /** 当前实例标识（hostname:port 或 INSTANCE_ID） */
    public String getInstanceId() {
        return instanceId;
    }

    private static String hostname() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (UnknownHostException e) {
            return "unknown-host";
        }
    }
}
