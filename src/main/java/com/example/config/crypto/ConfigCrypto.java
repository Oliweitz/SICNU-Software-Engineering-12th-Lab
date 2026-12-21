package com.example.config.crypto;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * 配置文件敏感值加密（AES-256-GCM）
 *
 * <p>配置写法：{@code ENC(<Base64(iv(12字节) || ciphertext || authTag(16字节))>)}， 主密钥来自环境变量 {@code
 * CONFIG_CRYPTO_KEY}（Spring 属性 {@code app.config.crypto.key}），由 {@link
 * EncryptedConfigEnvironmentPostProcessor} 在属性解析时自动解密，明文不落配置文件。
 *
 * <p>生成密文：{@code java -cp target/classes com.example.config.crypto.ConfigCrypto encrypt <明文>}（主密钥通过
 * {@code CONFIG_CRYPTO_KEY} 环境变量或第三个参数传入）。
 */
public final class ConfigCrypto {

    public static final String PREFIX = "ENC(";

    private static final int IV_BYTES = 12;

    private static final int TAG_BITS = 128;

    private static final SecureRandom RANDOM = new SecureRandom();

    private ConfigCrypto() {}

    /** 判断配置值是否为 ENC(...) 密文 */
    public static boolean isEncrypted(Object value) {
        return value instanceof String text && text.startsWith(PREFIX) && text.endsWith(")");
    }

    /** 加密明文并返回 ENC(...) 字符串 */
    public static String encrypt(String plaintext, String masterKey) {
        try {
            byte[] iv = new byte[IV_BYTES];
            RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, keyOf(masterKey), new GCMParameterSpec(TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[iv.length + encrypted.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(encrypted, 0, combined, iv.length, encrypted.length);
            return PREFIX + Base64.getEncoder().encodeToString(combined) + ")";
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("配置加密失败", e);
        }
    }

    /** 解密 ENC(...) 字符串为明文 */
    public static String decrypt(String encoded, String masterKey) {
        if (!isEncrypted(encoded)) {
            return encoded;
        }
        try {
            String body = encoded.substring(PREFIX.length(), encoded.length() - 1);
            byte[] combined = Base64.getDecoder().decode(body);
            if (combined.length <= IV_BYTES) {
                throw new IllegalArgumentException("密文长度非法");
            }
            byte[] iv = new byte[IV_BYTES];
            byte[] ciphertext = new byte[combined.length - IV_BYTES];
            System.arraycopy(combined, 0, iv, 0, IV_BYTES);
            System.arraycopy(combined, IV_BYTES, ciphertext, 0, ciphertext.length);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, keyOf(masterKey), new GCMParameterSpec(TAG_BITS, iv));
            return new String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("配置解密失败（请检查 CONFIG_CRYPTO_KEY 是否与加密时一致）", e);
        }
    }

    private static SecretKeySpec keyOf(String masterKey) throws GeneralSecurityException {
        if (masterKey == null || masterKey.isBlank()) {
            throw new IllegalArgumentException("主密钥不能为空");
        }
        byte[] key =
                MessageDigest.getInstance("SHA-256")
                        .digest(masterKey.getBytes(StandardCharsets.UTF_8));
        return new SecretKeySpec(key, "AES");
    }

    /**
     * 命令行工具：java -cp target/classes com.example.config.crypto.ConfigCrypto encrypt|decrypt <值>
     * [主密钥]
     */
    public static void main(String[] args) {
        if (args.length < 2) {
            System.err.println("Usage: ConfigCrypto <encrypt|decrypt> <value> [masterKey]");
            System.exit(2);
        }
        String mode = args[0].trim().toLowerCase(java.util.Locale.ROOT);
        String value = args[1];
        String masterKey = args.length >= 3 ? args[2] : System.getenv("CONFIG_CRYPTO_KEY");
        if (masterKey == null || masterKey.isBlank()) {
            System.err.println(
                    "Missing master key: pass it as 3rd argument or set CONFIG_CRYPTO_KEY");
            System.exit(2);
        }
        if ("encrypt".equals(mode)) {
            System.out.println(encrypt(value, masterKey));
        } else if ("decrypt".equals(mode)) {
            System.out.println(decrypt(value, masterKey));
        } else {
            System.err.println("Unknown mode: " + mode);
            System.exit(2);
        }
    }
}
