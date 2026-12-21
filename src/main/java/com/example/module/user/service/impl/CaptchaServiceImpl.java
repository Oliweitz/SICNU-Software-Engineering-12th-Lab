package com.example.module.user.service.impl;

import cn.hutool.captcha.CaptchaUtil;
import cn.hutool.captcha.LineCaptcha;
import com.example.common.BizException;
import com.example.common.ResultCode;
import com.example.common.cache.CacheStore;
import com.example.config.AuthProperties;
import com.example.module.user.dto.CaptchaVO;
import com.example.module.user.service.CaptchaService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 图形验证码实现（Hutool 线段干扰验证码）
 *
 * <p>验证码存 {@link CacheStore}（默认进程内，{@code app.cache.type=redis} 时共享），一次性使用： 校验时 {@code
 * getAndRemove} 取出即删，无论对错都不能重复使用；过期由缓存层的 TTL 保证。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CaptchaServiceImpl implements CaptchaService {

    /*
     * 代码导读（图形验证码）：
     * - generate(): 生成图片与 captchaId，验证码明文存 auth:captcha:{id}，TTL 来自 auth.captcha；
     * - verify(): 用 getAndRemove 读取即删除，验证码无论对错都只能使用一次，校验失败后必须刷新；
     * - 校验用常量时间比较，避免额外的时序泄漏；具体存储在内存还是 Redis 由 CacheStore 决定；
     * - 开发环境 debugCode 随响应返回，生产由 auth.captcha.expose-in-response 关闭。
     */
    /** 缓存键前缀：auth:captcha:{captchaId} */
    private static final String KEY_PREFIX = "auth:captcha:";

    private final AuthProperties authProperties;

    private final CacheStore cacheStore;

    @Override
    public CaptchaVO generate() {
        LineCaptcha captcha = CaptchaUtil.createLineCaptcha(130, 44, 4, 20);
        String captchaId = UUID.randomUUID().toString().replace("-", "");
        int expireMinutes = authProperties.getCaptcha().getExpireMinutes();
        String code = captcha.getCode().toUpperCase(Locale.ROOT);
        cacheStore.put(KEY_PREFIX + captchaId, code, Duration.ofMinutes(expireMinutes));
        String debugCode = authProperties.getCaptcha().isExposeInResponse() ? code : null;
        return new CaptchaVO(
                captchaId, captcha.getImageBase64Data(), expireMinutes * 60, debugCode);
    }

    @Override
    public void verify(String captchaId, String captchaCode) {
        Optional<String> stored =
                captchaId == null
                        ? Optional.empty()
                        : cacheStore.getAndRemove(KEY_PREFIX + captchaId);
        boolean valid =
                stored.isPresent()
                        && captchaCode != null
                        && MessageDigest.isEqual(
                                stored.get().getBytes(StandardCharsets.UTF_8),
                                captchaCode
                                        .trim()
                                        .toUpperCase(Locale.ROOT)
                                        .getBytes(StandardCharsets.UTF_8));
        if (!valid) {
            log.warn("图形验证码校验失败: captchaId={}", captchaId);
            throw new BizException(ResultCode.BAD_REQUEST, "图形验证码错误或已过期");
        }
    }
}
