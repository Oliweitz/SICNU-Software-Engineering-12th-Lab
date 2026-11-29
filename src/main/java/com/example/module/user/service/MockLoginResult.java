package com.example.module.user.service;

/**
 * 模拟 IdP 登录成功的结果
 *
 * @param location 携带 CAS ticket 的回调跳转地址
 * @param sessionId 新建的模拟 IdP 会话 id（由 Controller 写入 HttpOnly Cookie）
 */
public record MockLoginResult(String location, String sessionId) {}
