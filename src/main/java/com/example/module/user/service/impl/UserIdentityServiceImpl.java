package com.example.module.user.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.example.common.BizException;
import com.example.common.ResultCode;
import com.example.common.constants.IdentityProviders;
import com.example.module.user.entity.SysUser;
import com.example.module.user.entity.SysUserIdentity;
import com.example.module.user.mapper.SysUserIdentityMapper;
import com.example.module.user.mapper.UserMapper;
import com.example.module.user.service.UserIdentityService;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/** 外部身份绑定实现（CAS / OIDC → 本地 sys_user） */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserIdentityServiceImpl implements UserIdentityService {

    private final SysUserIdentityMapper identityMapper;

    private final UserMapper userMapper;

    @Override
    public Optional<SysUser> resolve(String provider, String externalId) {
        if (!StringUtils.hasText(externalId)) {
            return Optional.empty();
        }
        String normalizedProvider = normalizeProvider(provider);
        String normalizedExternalId = externalId.trim();

        SysUserIdentity binding =
                identityMapper.selectOne(
                        Wrappers.<SysUserIdentity>lambdaQuery()
                                .eq(SysUserIdentity::getProvider, normalizedProvider)
                                .eq(SysUserIdentity::getExternalId, normalizedExternalId));
        if (binding != null) {
            SysUser user = userMapper.selectById(binding.getUserId());
            if (user == null) {
                log.warn(
                        "外部身份绑定的本地用户不存在: provider={}, externalId={}, userId={}",
                        normalizedProvider,
                        normalizedExternalId,
                        binding.getUserId());
            }
            return Optional.ofNullable(user);
        }

        // 兼容：已有本地账号首次 SSO，且外部标识与登录名相同 → 自动建立绑定（不创建新账号）
        SysUser legacy =
                userMapper.selectOne(
                        Wrappers.<SysUser>lambdaQuery()
                                .eq(SysUser::getUsername, normalizedExternalId));
        if (legacy != null) {
            bind(legacy.getId(), normalizedProvider, normalizedExternalId);
            log.info(
                    "外部身份首次登录，按同名本地账号自动绑定: provider={}, externalId={}, userId={}",
                    normalizedProvider,
                    normalizedExternalId,
                    legacy.getId());
            return Optional.of(legacy);
        }
        return Optional.empty();
    }

    @Override
    @Transactional
    public void bind(Long userId, String provider, String externalId) {
        if (userId == null) {
            throw new BizException(ResultCode.BAD_REQUEST, "本地用户 id 不能为空");
        }
        String normalizedProvider = normalizeProvider(provider);
        String normalizedExternalId = normalizeExternalId(externalId);
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw new BizException(ResultCode.NOT_FOUND, "本地用户不存在：" + userId);
        }

        SysUserIdentity existing =
                identityMapper.selectOne(
                        Wrappers.<SysUserIdentity>lambdaQuery()
                                .eq(SysUserIdentity::getProvider, normalizedProvider)
                                .eq(SysUserIdentity::getExternalId, normalizedExternalId));
        if (existing != null) {
            if (existing.getUserId().equals(userId)) {
                return;
            }
            throw new BizException(ResultCode.CONFLICT, "该外部身份已绑定其他本地用户，请先解绑再重试");
        }

        SysUserIdentity binding = new SysUserIdentity();
        binding.setUserId(userId);
        binding.setProvider(normalizedProvider);
        binding.setExternalId(normalizedExternalId);
        identityMapper.insert(binding);
        log.info(
                "外部身份绑定成功: provider={}, externalId={}, userId={}",
                normalizedProvider,
                normalizedExternalId,
                userId);
    }

    @Override
    public Optional<SysUserIdentity> findBinding(String provider, String externalId) {
        if (!StringUtils.hasText(externalId)) {
            return Optional.empty();
        }
        return Optional.ofNullable(
                identityMapper.selectOne(
                        Wrappers.<SysUserIdentity>lambdaQuery()
                                .eq(SysUserIdentity::getProvider, normalizeProvider(provider))
                                .eq(SysUserIdentity::getExternalId, externalId.trim())));
    }

    private String normalizeProvider(String provider) {
        String value = provider == null ? "" : provider.trim();
        if (!IdentityProviders.ALL.contains(value)) {
            throw new BizException(ResultCode.BAD_REQUEST, "身份提供方不合法：" + provider);
        }
        return value;
    }

    private String normalizeExternalId(String externalId) {
        String value = externalId == null ? "" : externalId.trim();
        if (!StringUtils.hasText(value)) {
            throw new BizException(ResultCode.BAD_REQUEST, "外部身份标识不能为空");
        }
        return value;
    }
}
