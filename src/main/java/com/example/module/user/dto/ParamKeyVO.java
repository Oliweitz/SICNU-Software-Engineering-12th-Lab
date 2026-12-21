package com.example.module.user.dto;

/**
 * 接口参数加密公钥（GET /api/v1/auth/param-key）
 *
 * @param algorithm 加密算法（RSA-OAEP-SHA-256）
 * @param publicKey X.509 SubjectPublicKeyInfo Base64；参数加密未启用时为 null（前端回退明文）
 */
public record ParamKeyVO(String algorithm, String publicKey) {}
