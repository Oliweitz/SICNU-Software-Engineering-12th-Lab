package com.example.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.config.crypto.ParamCrypto;
import com.example.config.crypto.ParamCryptoProperties;
import com.example.module.user.dto.LoginRequest;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 自定义注解 @DecryptField + RequestBodyAdvice：先解密再执行 Bean Validation */
class DecryptRequestBodyAdviceTest {

    private static ValidatorFactory factory;

    private static Validator validator;

    private static ParamCrypto crypto;

    private static DecryptRequestBodyAdvice advice;

    @BeforeAll
    static void setUp() throws Exception {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keyPair = generator.generateKeyPair();
        ParamCryptoProperties properties = new ParamCryptoProperties();
        properties.setPrivateKey(
                Base64.getEncoder().encodeToString(keyPair.getPrivate().getEncoded()));
        crypto = new ParamCrypto(properties);
        advice = new DecryptRequestBodyAdvice(crypto);
    }

    @AfterAll
    static void tearDown() {
        factory.close();
    }

    @Test
    @DisplayName("LoginRequest.password 标注 @DecryptField：密文解密后通过 Bean Validation")
    void decryptsAnnotatedFieldBeforeValidation() {
        LoginRequest request = new LoginRequest();
        request.setUsername("student");
        request.setPassword(crypto.encrypt("StrongPass123"));
        request.setCaptchaId("captcha-1");
        request.setCaptchaCode("ABCD");

        assertTrue(advice.supports(null, LoginRequest.class, null));
        advice.afterBodyRead(request, null, null, LoginRequest.class, null);

        assertEquals("StrongPass123", request.getPassword());
        assertTrue(validator.validate(request).isEmpty());
        assertFalse(advice.supports(null, String.class, null));
    }

    @Test
    @DisplayName("明文密码保持兼容（不因缺少 ENC1: 前缀失败）")
    void keepsPlaintextPasswordCompatible() {
        LoginRequest request = new LoginRequest();
        request.setUsername("student");
        request.setPassword("plain-password");
        request.setCaptchaId("captcha-1");
        request.setCaptchaCode("ABCD");

        advice.afterBodyRead(request, null, null, LoginRequest.class, null);

        assertEquals("plain-password", request.getPassword());
        assertTrue(validator.validate(request).isEmpty());
    }
}
