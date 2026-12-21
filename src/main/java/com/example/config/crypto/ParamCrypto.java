package com.example.config.crypto;

import com.example.common.BizException;
import com.example.common.ResultCode;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.MGF1ParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 接口参数传输加密（RSA-OAEP-SHA-256）
 *
 * <p>前端用 {@code GET /api/v1/auth/param-key} 返回的公钥加密敏感字段，密文格式 {@code ENC1:<Base64>}； 服务端由 {@code
 * DecryptRequestBodyAdvice} 依据 {@code @DecryptField} 注解在 Bean Validation 之前解密。 未携带 {@code ENC1:}
 * 前缀的值（旧客户端/自动化测试）按明文原样使用，保持向后兼容。
 */
@Slf4j
@Component
public class ParamCrypto {

    public static final String PREFIX = "ENC1:";

    public static final String ALGORITHM = "RSA-OAEP-SHA-256";

    private static final String TRANSFORMATION = "RSA/ECB/OAEPPadding";

    private final boolean enabled;

    private final RSAPrivateCrtKey privateKey;

    private final RSAPublicKey publicKey;

    public ParamCrypto(ParamCryptoProperties properties) {
        if (!properties.isEnabled() || !StringUtils.hasText(properties.getPrivateKey())) {
            if (properties.isEnabled()) {
                log.warn("未配置 app.security.param-crypto.private-key，参数解密关闭（按明文兼容处理）");
            }
            this.enabled = false;
            this.privateKey = null;
            this.publicKey = null;
            return;
        }
        try {
            String cleaned =
                    properties
                            .getPrivateKey()
                            .replaceAll("-----BEGIN [A-Z ]+-----", "")
                            .replaceAll("-----END [A-Z ]+-----", "")
                            .replaceAll("\\s", "");
            byte[] der = Base64.getDecoder().decode(cleaned);
            KeyFactory keyFactory = KeyFactory.getInstance("RSA");
            RSAPrivateCrtKey priv =
                    (RSAPrivateCrtKey) keyFactory.generatePrivate(new PKCS8EncodedKeySpec(der));
            RSAPublicKey pub =
                    (RSAPublicKey)
                            keyFactory.generatePublic(
                                    new RSAPublicKeySpec(
                                            priv.getModulus(), priv.getPublicExponent()));
            this.enabled = true;
            this.privateKey = priv;
            this.publicKey = pub;
            log.info("接口参数传输加密已启用（{}）", ALGORITHM);
        } catch (GeneralSecurityException | RuntimeException e) {
            throw new IllegalStateException(
                    "app.security.param-crypto.private-key 无效（需 PKCS#8 RSA 私钥）", e);
        }
    }

    public boolean isEnabled() {
        return enabled;
    }

    /** 公钥（X.509 SubjectPublicKeyInfo Base64），前端用 WebCrypto 导入后加密 */
    public String publicKeyBase64() {
        return enabled ? Base64.getEncoder().encodeToString(publicKey.getEncoded()) : null;
    }

    /** 仅当值以 ENC1: 开头时才解密；否则原样返回（明文兼容） */
    public String decryptIfEncrypted(String value) {
        if (!enabled || value == null || !value.startsWith(PREFIX)) {
            return value;
        }
        try {
            byte[] cipherBytes = Base64.getDecoder().decode(value.substring(PREFIX.length()));
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, privateKey, oaepSpec());
            return new String(cipher.doFinal(cipherBytes), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            log.warn("接口参数解密失败: {}", e.getMessage());
            throw new BizException(ResultCode.BAD_REQUEST, "加密参数解密失败，请刷新页面后重试");
        }
    }

    /** 供测试/联调工具加密明文（与前端 WebCrypto RSA-OAEP SHA-256 一致） */
    public String encrypt(String plaintext) {
        if (!enabled) {
            throw new IllegalStateException("参数加密未启用");
        }
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, publicKey, oaepSpec());
            byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            return PREFIX + Base64.getEncoder().encodeToString(encrypted);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("参数加密失败", e);
        }
    }

    private static OAEPParameterSpec oaepSpec() {
        return new OAEPParameterSpec(
                "SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT);
    }
}
