package com.example.config;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.example.common.BizException;
import com.example.common.constants.IdentityProviders;
import com.example.common.enums.Role;
import com.example.common.util.MaskUtil;
import com.example.module.user.entity.MockSsoAccount;
import com.example.module.user.entity.SysUser;
import com.example.module.user.mapper.MockSsoAccountMapper;
import com.example.module.user.mapper.UserMapper;
import com.example.module.user.service.RbacService;
import com.example.module.user.service.UserIdentityService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * 开发环境演示账号初始化
 *
 * <p>仅当 {@code auth.seed.enabled=true}（dev 默认开启）时执行，幂等：
 *
 * <ul>
 *   <li>admin / admin123 —— 管理员
 *   <li>teacher / teacher123 —— 教师
 *   <li>student / student123 —— 师范生
 * </ul>
 *
 * <p>数据库未就绪时只记录警告，不阻断应用启动（与 Hikari 懒初始化策略一致）。 生产环境必须保持 {@code
 * auth.seed.enabled=false}，并在首次上线后立即修改演示密码。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "auth.seed.enabled", havingValue = "true")
public class DataInitializer implements ApplicationRunner {

    private final UserMapper userMapper;

    private final MockSsoAccountMapper mockSsoAccountMapper;

    private final PasswordEncoder passwordEncoder;

    private final RbacService rbacService;

    private final UserIdentityService userIdentityService;

    @Override
    public void run(ApplicationArguments args) {
        try {
            seed(
                    "admin",
                    "admin123",
                    "系统管理员",
                    "13900000000",
                    "admin@example.com",
                    Role.ADMIN,
                    null,
                    null);
            seed(
                    "teacher",
                    "teacher123",
                    "李老师",
                    "13900000001",
                    "teacher@example.com",
                    Role.TEACHER,
                    null,
                    null);
            seed(
                    "student",
                    "student123",
                    "王同学",
                    "13900000002",
                    "student@example.com",
                    Role.STUDENT,
                    "CHINESE_EDU",
                    "2024");
            seedMockSso("20240001", "school123", "王同学（学校账号）", "student");
            seedMockSso("T0001", "school123", "李老师（学校账号）", "teacher");
            seedMockSso("admin001", "school123", "系统管理员（学校账号）", "admin");
            log.info("演示账号已就绪（仅开发环境）：admin/admin123、teacher/teacher123、student/student123");
            log.info(
                    "模拟 IdP 账号已就绪（仅开发环境）：20240001/school123 → student、T0001/school123 → teacher、admin001/school123 → admin");
        } catch (Exception e) {
            log.warn("演示账号初始化跳过（数据库可能尚未就绪或未执行 V3/V4/V5/V6 迁移）: {}", e.getMessage());
        }
    }

    private void seed(
            String username,
            String rawPassword,
            String realName,
            String phone,
            String email,
            Role role,
            String major,
            String grade) {
        SysUser user =
                userMapper.selectOne(
                        Wrappers.<SysUser>lambdaQuery().eq(SysUser::getUsername, username));
        if (user == null) {
            boolean contactTaken =
                    userMapper.selectCount(
                                    Wrappers.<SysUser>lambdaQuery()
                                            .eq(SysUser::getPhone, phone)
                                            .or()
                                            .eq(SysUser::getEmail, email))
                            > 0;
            if (contactTaken) {
                log.warn("演示账号 {} 的手机号/邮箱已被占用，跳过创建", username);
                return;
            }
            user = new SysUser();
            user.setUsername(username);
            user.setPassword(passwordEncoder.encode(rawPassword));
            user.setRealName(realName);
            user.setPhone(phone);
            user.setEmail(email);
            user.setMajor(major);
            user.setGrade(grade);
            userMapper.insert(user);
            log.info(
                    "已创建演示账号: username={}, phone={}, email={}",
                    username,
                    MaskUtil.maskPhone(phone),
                    MaskUtil.maskEmail(email));
        }
        rbacService.assignRole(user.getId(), role);
    }

    /**
     * 开发环境模拟学校账号：与本地账号完全独立，仅用于演示统一身份认证。
     *
     * <p>密码用 BCrypt 存储；已有账号不重置密码，绑定操作幂等。
     */
    private void seedMockSso(
            String externalId, String rawPassword, String displayName, String localUsername) {
        SysUser local =
                userMapper.selectOne(
                        Wrappers.<SysUser>lambdaQuery().eq(SysUser::getUsername, localUsername));
        if (local == null) {
            log.warn("模拟学校账号 {} 跳过：本地用户 {} 不存在", externalId, localUsername);
            return;
        }
        MockSsoAccount account =
                mockSsoAccountMapper.selectOne(
                        Wrappers.<MockSsoAccount>lambdaQuery()
                                .eq(MockSsoAccount::getExternalId, externalId));
        if (account == null) {
            account = new MockSsoAccount();
            account.setExternalId(externalId);
            account.setPassword(passwordEncoder.encode(rawPassword));
            account.setDisplayName(displayName);
            account.setEnabled(1);
            mockSsoAccountMapper.insert(account);
            log.info("已创建模拟学校账号: externalId={}, localUsername={}", externalId, localUsername);
        }
        try {
            userIdentityService.bind(local.getId(), IdentityProviders.CAS_MOCK, externalId);
        } catch (BizException e) {
            log.warn("模拟学校账号 {} 绑定本地用户 {} 失败: {}", externalId, localUsername, e.getMessage());
        }
    }
}
