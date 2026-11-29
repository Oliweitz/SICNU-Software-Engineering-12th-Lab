package com.example.common.constants;

import java.util.Set;

/**
 * 身份提供方编码（与 sys_dict_item 的 identity_provider 字典逐条对应）
 *
 * <p>存入 {@code sys_user_identity.provider}；CAS/OIDC 返回的外部身份先按 (provider, externalId) 找到本地用户，再加载本地
 * RBAC 权限。
 */
public final class IdentityProviders {

    /** 内置模拟 CAS（课程演示，账号存 mock_sso_account） */
    public static final String CAS_MOCK = "CAS_MOCK";

    /** 真实学校 CAS（CAS 3.0 serviceValidate） */
    public static final String CAS_REAL = "CAS_REAL";

    /** 标准 OIDC（预留 Keycloak / 学校 IdP） */
    public static final String OIDC = "OIDC";

    /** 全部合法取值（与字典 identity_provider 一致） */
    public static final Set<String> ALL = Set.of(CAS_MOCK, CAS_REAL, OIDC);

    private IdentityProviders() {}
}
