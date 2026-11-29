package com.example.module.user.service;

import com.example.module.user.entity.SysUser;
import com.example.module.user.entity.SysUserIdentity;
import java.util.Optional;

/**
 * 外部身份（CAS / OIDC）与本地用户的绑定服务
 *
 * <p>统一身份认证只确认外部身份，不直接创建本地账号；授权仍以本地 sys_user 与 RBAC 为准。
 */
public interface UserIdentityService {

    /**
     * 按 provider + externalId 找到本地用户
     *
     * <p>未登记绑定时，若本地存在同登录名的用户，会按同名账号做一次兼容绑定 （这是「已有本地账号首次 SSO」的常见做法，不创建新账号）。
     */
    Optional<SysUser> resolve(String provider, String externalId);

    /**
     * 绑定外部身份到本地用户（幂等）
     *
     * <p>同一外部身份已绑定其他用户时抛冲突，避免一个学校账号映射到两个本地账号。
     */
    void bind(Long userId, String provider, String externalId);

    /** 查询绑定记录（不存在返回空） */
    Optional<SysUserIdentity> findBinding(String provider, String externalId);
}
