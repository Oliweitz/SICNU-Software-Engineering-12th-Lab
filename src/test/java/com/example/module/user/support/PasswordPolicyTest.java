package com.example.module.user.support;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.example.common.BizException;
import com.example.common.ResultCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 密码强度校验（见 docs/安全漏洞检测报告.md 3.11） */
class PasswordPolicyTest {

    @Test
    @DisplayName("强口令通过：字母 + 数字且非弱口令")
    void acceptsStrongPasswords() {
        assertDoesNotThrow(() -> PasswordPolicy.validate("Secur3Pass"));
        assertDoesNotThrow(() -> PasswordPolicy.validate("abc123xyz"));
        assertDoesNotThrow(() -> PasswordPolicy.validate("P@ssw0rd2026"));
    }

    @Test
    @DisplayName("常见弱口令、纯数字、重复字符、纯字母均被拒绝")
    void rejectsWeakPasswords() {
        assertRejected("123456", "常见弱口令");
        assertRejected("111111", "常见弱口令");
        assertRejected("password", "常见弱口令");
        assertRejected("admin123", "常见弱口令（演示种子口令）");
        assertRejected("1234567", "纯数字");
        assertRejected("aaaaaaaa", "重复字符");
        assertRejected("abcdef", "无数字");
    }

    @Test
    @DisplayName("长度不在 6-32 位或为空均被拒绝")
    void rejectsIllegalLength() {
        assertRejected(null, "null");
        assertRejected("a1b2", "过短");
        assertRejected("a1" + "x".repeat(31), "过长");
    }

    private static void assertRejected(String password, String reason) {
        BizException ex =
                assertThrows(
                        BizException.class,
                        () -> PasswordPolicy.validate(password),
                        "应拒绝密码（" + reason + "）: " + password);
        assertEquals(ResultCode.BAD_REQUEST, ex.getResultCode(), "密码错误应返回参数错误");
    }
}
