package com.example.config.crypto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

/** 配置项 ENC(...) 加解密与 Environment 透明解密 */
class ConfigCryptoTest {

    private static final String KEY = "unit-test-config-master-key";

    @Test
    @DisplayName("AES-256-GCM 加解密往返：同一明文两次密文不同，错误主密钥解密失败")
    void encryptDecryptRoundTrip() {
        String first = ConfigCrypto.encrypt("jwt-secret-plain", KEY);
        String second = ConfigCrypto.encrypt("jwt-secret-plain", KEY);

        assertTrue(first.startsWith("ENC(") && first.endsWith(")"), first);
        assertTrue(ConfigCrypto.isEncrypted(first));
        assertNotEquals(first, second, "随机 IV 应使每次密文不同");
        assertEquals("jwt-secret-plain", ConfigCrypto.decrypt(first, KEY));
        assertFalse(ConfigCrypto.isEncrypted("plain-value"));
        assertEquals("plain-value", ConfigCrypto.decrypt("plain-value", KEY));
        assertThrows(IllegalStateException.class, () -> ConfigCrypto.decrypt("ENC(AAAA)", KEY));
        assertThrows(IllegalStateException.class, () -> ConfigCrypto.decrypt(first, "wrong-key"));
    }

    @Test
    @DisplayName("EnvironmentPostProcessor：读取 ENC 配置时透明解密，普通值原样返回")
    void postProcessorDecryptsEnvironmentProperties() {
        StandardEnvironment environment = new StandardEnvironment();
        Map<String, Object> properties = new HashMap<>();
        properties.put("app.config.crypto.key", KEY);
        properties.put("demo.secret", ConfigCrypto.encrypt("hello-secret", KEY));
        properties.put("demo.plain", "hello-plain");
        environment.getPropertySources().addFirst(new MapPropertySource("unit-test", properties));

        new EncryptedConfigEnvironmentPostProcessor()
                .postProcessEnvironment(environment, new SpringApplication());

        assertEquals("hello-secret", environment.getProperty("demo.secret"));
        assertEquals("hello-plain", environment.getProperty("demo.plain"));
    }

    @Test
    @DisplayName("缺少主密钥时读取 ENC 配置抛出明确异常（fail-fast）")
    void missingMasterKeyFailsFast() {
        StandardEnvironment environment = new StandardEnvironment();
        Map<String, Object> properties = new HashMap<>();
        properties.put("demo.secret", ConfigCrypto.encrypt("hello-secret", KEY));
        environment.getPropertySources().addFirst(new MapPropertySource("unit-test", properties));

        new EncryptedConfigEnvironmentPostProcessor()
                .postProcessEnvironment(environment, new SpringApplication());

        IllegalStateException error =
                assertThrows(
                        IllegalStateException.class, () -> environment.getProperty("demo.secret"));
        assertTrue(error.getMessage().contains("CONFIG_CRYPTO_KEY"), error.getMessage());
    }
}
