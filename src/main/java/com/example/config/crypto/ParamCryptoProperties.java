package com.example.config.crypto;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** 接口参数传输加密配置（{@code app.security.param-crypto.*}） */
@Data
@Component
@ConfigurationProperties(prefix = "app.security.param-crypto")
public class ParamCryptoProperties {

    /** 是否启用参数解密（关闭时 @DecryptField 注解不生效，字段按原文使用） */
    private boolean enabled = true;

    /**
     * RSA 私钥（PKCS#8 Base64，可带 PEM 头尾）；为空时自动禁用参数解密并告警（兼容明文）。
     *
     * <p>开发环境默认密钥见 application-dev.yml（仅用于本地/演示）；生产必须通过环境变量 {@code PARAM_CRYPTO_PRIVATE_KEY}
     * 注入独立密钥，且多实例共享同一密钥。
     */
    private String privateKey = "";
}
