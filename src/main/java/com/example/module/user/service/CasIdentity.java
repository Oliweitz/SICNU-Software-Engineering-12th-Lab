package com.example.module.user.service;

/**
 * CAS 回调确认后的外部身份
 *
 * @param provider 身份提供方（CAS_MOCK / CAS_REAL）
 * @param externalId 外部唯一标识（CAS 学号 / 工号）
 * @param displayName 外部身份显示名（模拟 IdP 才有，真实 CAS 通常为空）
 */
public record CasIdentity(String provider, String externalId, String displayName) {}
