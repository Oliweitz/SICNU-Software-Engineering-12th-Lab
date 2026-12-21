package com.example.config.crypto;

import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySource;
import org.springframework.util.StringUtils;

/**
 * 配置项透明解密：把 Environment 中所有可枚举属性源包一层，读取到 {@code ENC(...)} 时用主密钥解密。
 *
 * <p>注册方式见 {@code META-INF/spring.factories} 的 {@code
 * org.springframework.boot.EnvironmentPostProcessor}； 排在所有配置加载之后执行（{@link
 * Ordered#LOWEST_PRECEDENCE}），因此 application.yml / application-dev.yml 中的 {@code jwt.secret:
 * ENC(...)} 可被任何 {@code @Value}/${...}} 解析到明文；环境变量（如 {@code JWT_SECRET}）优先级更高， 直接覆盖解密结果。
 *
 * <p>主密钥优先级：{@code app.config.crypto.key} 属性（application-dev.yml 给出仅开发用的默认值） → 环境变量 {@code
 * CONFIG_CRYPTO_KEY}。生产必须通过环境变量注入主密钥。
 */
public class EncryptedConfigEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    static final String KEY_PROPERTY = "app.config.crypto.key";

    @Override
    public void postProcessEnvironment(
            ConfigurableEnvironment environment, SpringApplication application) {
        String masterKey = environment.getProperty(KEY_PROPERTY);
        if (!StringUtils.hasText(masterKey)) {
            masterKey = environment.getProperty("CONFIG_CRYPTO_KEY");
        }
        MutablePropertySources sources = environment.getPropertySources();
        List<PropertySource<?>> originals = new ArrayList<>();
        for (PropertySource<?> source : sources) {
            if (source instanceof EnumerablePropertySource<?>
                    && !(source instanceof EncryptedPropertySource)) {
                originals.add(source);
            }
        }
        for (PropertySource<?> source : originals) {
            sources.replace(
                    source.getName(),
                    new EncryptedPropertySource((EnumerablePropertySource<?>) source, masterKey));
        }
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }

    /** 包装原属性源：仅对 ENC(...) 值解密，其余原样返回 */
    static class EncryptedPropertySource
            extends EnumerablePropertySource<EnumerablePropertySource<?>> {

        private final String masterKey;

        EncryptedPropertySource(EnumerablePropertySource<?> source, String masterKey) {
            super(source.getName(), source);
            this.masterKey = masterKey;
        }

        @Override
        public Object getProperty(String name) {
            Object value = source.getProperty(name);
            if (!ConfigCrypto.isEncrypted(value)) {
                return value;
            }
            if (!StringUtils.hasText(masterKey)) {
                throw new IllegalStateException(
                        "配置项 "
                                + name
                                + " 为 ENC(...) 密文，但未配置主密钥 CONFIG_CRYPTO_KEY（"
                                + KEY_PROPERTY
                                + "）");
            }
            return ConfigCrypto.decrypt((String) value, masterKey);
        }

        @Override
        public String[] getPropertyNames() {
            return source.getPropertyNames();
        }
    }
}
