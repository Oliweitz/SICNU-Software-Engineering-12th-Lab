package com.example.security;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标记请求体 DTO 中的加密字段：{@link DecryptRequestBodyAdvice} 在 Bean Validation 之前用 RSA 私钥解密。
 *
 * <p>被标记字段的值若以 {@code ENC1:} 开头则解密，否则按明文原样使用（兼容旧客户端/测试）。
 */
@Documented
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
public @interface DecryptField {}
