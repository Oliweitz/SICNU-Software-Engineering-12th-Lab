package com.example.module.user.service.impl;

import com.example.common.BizException;
import com.example.common.ResultCode;
import com.example.common.cache.CacheStore;
import com.example.config.AuthProperties;
import com.example.module.user.channel.EmailCodeSender;
import com.example.module.user.channel.SmsSender;
import com.example.module.user.enums.CodeChannel;
import com.example.module.user.enums.CodeScene;
import com.example.module.user.service.VerificationCodeService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 短信/邮箱验证码实现
 *
 * <p>状态存 {@link CacheStore}（默认进程内，{@code app.cache.type=redis} 时多实例共享），三组键：
 *
 * <ul>
 *   <li>{@code auth:code:{scene}:{target}} —— 验证码，TTL = 有效期
 *   <li>{@code auth:code:resend:{scene}:{target}} —— 重发冷却占位，TTL = 冷却秒数（{@code putIfAbsent} 保证并发安全）
 *   <li>{@code auth:code:try:{scene}:{target}} —— 已校验次数，超过上限即作废
 * </ul>
 *
 * <p>验证码一次性使用；同一目标同一场景冷却期内不能重发；连续校验失败到上限即作废。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class VerificationCodeServiceImpl implements VerificationCodeService {

    private static final Pattern PHONE_PATTERN = Pattern.compile("^1[3-9]\\d{9}$");

    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private static final SecureRandom RANDOM = new SecureRandom();

    private static final String CODE_PREFIX = "auth:code:";

    private static final String RESEND_PREFIX = "auth:code:resend:";

    private static final String TRY_PREFIX = "auth:code:try:";

    private final AuthProperties authProperties;

    private final SmsSender smsSender;

    private final EmailCodeSender emailCodeSender;

    private final CacheStore cacheStore;

    @Override
    public String send(CodeScene scene, CodeChannel channel, String target) {
        String normalized = normalizeTarget(target);
        validateTarget(channel, normalized);

        AuthProperties.Code config = authProperties.getCode();
        String code = generateCode();
        String codeKey = CODE_PREFIX + key(scene, normalized);
        String resendKey = RESEND_PREFIX + key(scene, normalized);

        Optional<Duration> cooling = cacheStore.ttl(resendKey);
        if (cooling.isPresent()) {
            long waitSeconds = Math.max(1, (cooling.get().toMillis() + 999) / 1000);
            throw new BizException(ResultCode.BAD_REQUEST, "发送过于频繁，请 " + waitSeconds + " 秒后再试");
        }
        if (!cacheStore.putIfAbsent(
                resendKey, "1", Duration.ofSeconds(config.getResendSeconds()))) {
            // 并发重发：另一个请求刚占住冷却位
            throw new BizException(ResultCode.BAD_REQUEST, "发送过于频繁，请稍后再试");
        }
        cacheStore.put(codeKey, code, Duration.ofMinutes(config.getExpireMinutes()));
        // 重新发送时校验次数从 0 开始
        cacheStore.remove(TRY_PREFIX + key(scene, normalized));

        try {
            if (channel == CodeChannel.SMS) {
                smsSender.send(normalized, code, scene, config.getExpireMinutes());
            } else {
                emailCodeSender.send(normalized, code, scene, config.getExpireMinutes());
            }
        } catch (RuntimeException e) {
            // 发送失败时释放冷却与验证码，允许用户立即重试
            cacheStore.remove(resendKey);
            cacheStore.remove(codeKey);
            throw e;
        }
        log.info(
                "验证码已发送: scene={}, channel={}, provider={}",
                scene,
                channel,
                channel == CodeChannel.SMS
                        ? smsSender.providerName()
                        : emailCodeSender.providerName());
        return code;
    }

    @Override
    public boolean verify(CodeScene scene, String target, String code) {
        String normalized = normalizeTarget(target);
        String suffix = key(scene, normalized);
        String codeKey = CODE_PREFIX + suffix;
        String tryKey = TRY_PREFIX + suffix;

        Optional<String> stored = cacheStore.get(codeKey);
        if (stored.isEmpty()) {
            return false;
        }
        byte[] expected = stored.get().getBytes(StandardCharsets.UTF_8);
        byte[] actual = code == null ? new byte[0] : code.trim().getBytes(StandardCharsets.UTF_8);
        if (MessageDigest.isEqual(expected, actual)) {
            // 一次性使用：成功即删除验证码、冷却占位与计数
            cacheStore.remove(codeKey);
            cacheStore.remove(RESEND_PREFIX + suffix);
            cacheStore.remove(tryKey);
            return true;
        }

        AuthProperties.Code config = authProperties.getCode();
        long attempts = cacheStore.increment(tryKey, Duration.ofMinutes(config.getExpireMinutes()));
        if (attempts >= config.getMaxVerifyAttempts()) {
            cacheStore.remove(codeKey);
            cacheStore.remove(RESEND_PREFIX + suffix);
            cacheStore.remove(tryKey);
            log.warn("验证码校验超过最大次数，已作废: scene={}", scene);
        }
        return false;
    }

    @Override
    public CodeChannel detectChannel(String target) {
        String normalized = normalizeTarget(target);
        if (EMAIL_PATTERN.matcher(normalized).matches()) {
            return CodeChannel.EMAIL;
        }
        if (PHONE_PATTERN.matcher(normalized).matches()) {
            return CodeChannel.SMS;
        }
        throw new BizException(ResultCode.BAD_REQUEST, "请输入正确的手机号或邮箱");
    }

    @Override
    public String normalizeTarget(String target) {
        if (target == null) {
            return "";
        }
        String normalized = target.trim();
        return normalized.contains("@") ? normalized.toLowerCase(Locale.ROOT) : normalized;
    }

    @Override
    public boolean isContact(String target) {
        String normalized = normalizeTarget(target);
        return PHONE_PATTERN.matcher(normalized).matches()
                || EMAIL_PATTERN.matcher(normalized).matches();
    }

    private void validateTarget(CodeChannel channel, String target) {
        boolean valid =
                switch (channel) {
                    case SMS -> PHONE_PATTERN.matcher(target).matches();
                    case EMAIL -> EMAIL_PATTERN.matcher(target).matches();
                };
        if (!valid) {
            throw new BizException(ResultCode.BAD_REQUEST, "请输入正确的手机号或邮箱");
        }
    }

    private String generateCode() {
        return String.format("%06d", RANDOM.nextInt(1_000_000));
    }

    private String key(CodeScene scene, String target) {
        return scene.name() + ":" + target;
    }
}
