package com.example.module.user.support;

import com.example.common.BizException;
import com.example.common.ResultCode;
import java.util.Locale;
import java.util.Set;

/**
 * 密码强度校验（见 docs/安全漏洞检测报告.md 3.11）
 *
 * <p>注册与找回密码共用同一套规则，避免只堵注册入口而绕过改密接口。
 */
public final class PasswordPolicy {

    /** 常见弱口令（小写比较） */
    private static final Set<String> COMMON_WEAK =
            Set.of(
                    "123456",
                    "111111",
                    "12345678",
                    "password",
                    "qwerty",
                    "abc123",
                    "admin123",
                    "teacher123",
                    "student123");

    private PasswordPolicy() {}

    /**
     * 校验密码强度：长度 6-32、非常见弱口令、非纯数字、非重复字符，且同时包含字母与数字。
     *
     * @param raw 明文密码
     * @throws BizException 不满足强度要求时抛出 1001 参数错误
     */
    public static void validate(String raw) {
        if (raw == null || raw.length() < 6 || raw.length() > 32) {
            throw new BizException(ResultCode.BAD_REQUEST, "密码长度须为 6-32 位");
        }
        if (COMMON_WEAK.contains(raw.toLowerCase(Locale.ROOT))) {
            throw new BizException(ResultCode.BAD_REQUEST, "密码过于简单，请更换");
        }
        if (raw.matches("^\\d+$")) {
            throw new BizException(ResultCode.BAD_REQUEST, "密码不能为纯数字");
        }
        if (raw.matches("^(.)\\1+$")) {
            throw new BizException(ResultCode.BAD_REQUEST, "密码不能为重复字符");
        }
        if (!raw.matches("^(?=.*[A-Za-z])(?=.*\\d).{6,32}$")) {
            throw new BizException(ResultCode.BAD_REQUEST, "密码需同时包含字母和数字");
        }
    }
}
