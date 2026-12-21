package com.example.config.crypto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.common.BizException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 接口参数 RSA-OAEP 传输加密：加解密往返、明文兼容、密文损坏报错、未配置私钥自动禁用 */
class ParamCryptoTest {

    private static ParamCrypto crypto;

    @BeforeAll
    static void setUp() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keyPair = generator.generateKeyPair();
        ParamCryptoProperties properties = new ParamCryptoProperties();
        properties.setPrivateKey(
                Base64.getEncoder().encodeToString(keyPair.getPrivate().getEncoded()));
        crypto = new ParamCrypto(properties);
    }

    @Test
    @DisplayName("公钥加密 → 私钥解密：ENC1: 密文还原明文，同一明文每次密文不同")
    void encryptThenDecrypt() {
        String first = crypto.encrypt("StrongPass123");
        String second = crypto.encrypt("StrongPass123");

        assertTrue(crypto.isEnabled());
        assertNotNull(crypto.publicKeyBase64());
        assertTrue(first.startsWith(ParamCrypto.PREFIX));
        assertFalse(first.equals(second), "RSA-OAEP 带随机填充，每次密文应不同");
        assertEquals("StrongPass123", crypto.decryptIfEncrypted(first));
        assertEquals("StrongPass123", crypto.decryptIfEncrypted(second));
    }

    @Test
    @DisplayName("兼容旧客户端/测试：非 ENC1: 前缀按明文原样返回；损坏密文报业务异常")
    void plaintextCompatibilityAndTamperedCiphertext() {
        assertEquals("plain-password", crypto.decryptIfEncrypted("plain-password"));
        assertNull(crypto.decryptIfEncrypted(null));

        String encrypted = crypto.encrypt("StrongPass123");
        String tampered = encrypted.substring(0, encrypted.length() - 4) + "AAAA";
        assertThrows(BizException.class, () -> crypto.decryptIfEncrypted(tampered));
    }

    @Test
    @DisplayName("未配置私钥时自动禁用，不抛异常且按明文兼容")
    void disabledWhenPrivateKeyMissing() {
        ParamCryptoProperties properties = new ParamCryptoProperties();
        properties.setPrivateKey("");
        ParamCrypto disabled = new ParamCrypto(properties);

        assertFalse(disabled.isEnabled());
        assertNull(disabled.publicKeyBase64());
        assertEquals("plain", disabled.decryptIfEncrypted("plain"));
    }
}
