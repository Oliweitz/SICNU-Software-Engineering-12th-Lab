package com.example.module.user.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.common.BizException;
import com.example.common.PageResult;
import com.example.common.ResultCode;
import com.example.common.enums.Role;
import com.example.common.util.MaskUtil;
import com.example.module.dict.dto.DictItemVO;
import com.example.module.dict.service.DictService;
import com.example.module.user.dto.UserAdminUpdateRequest;
import com.example.module.user.dto.UserCreateRequest;
import com.example.module.user.dto.UserProfileUpdateRequest;
import com.example.module.user.dto.UserProfileVO;
import com.example.module.user.dto.UserSummaryVO;
import com.example.module.user.entity.SysRole;
import com.example.module.user.entity.SysUser;
import com.example.module.user.entity.SysUserPermission;
import com.example.module.user.entity.SysUserRole;
import com.example.module.user.mapper.SysRoleMapper;
import com.example.module.user.mapper.SysUserPermissionMapper;
import com.example.module.user.mapper.SysUserRoleMapper;
import com.example.module.user.mapper.UserMapper;
import com.example.module.user.service.RbacService;
import com.example.module.user.service.UserService;
import com.example.module.user.support.PasswordPolicy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/** 用户资料与管理员用户管理实现 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserServiceImpl implements UserService {

    private final UserMapper userMapper;

    private final DictService dictService;

    private final RbacService rbacService;

    private final SysRoleMapper roleMapper;

    private final SysUserRoleMapper userRoleMapper;

    private final SysUserPermissionMapper userPermissionMapper;

    private final PasswordEncoder passwordEncoder;

    @Override
    public UserProfileVO getProfile(Long userId) {
        return toVo(findUser(userId));
    }

    @Override
    @Transactional
    public UserProfileVO updateProfile(Long userId, UserProfileUpdateRequest request) {
        SysUser user = findUser(userId);
        String major = normalize(request.getMajor());
        String grade = normalize(request.getGrade());
        validateDictItem("major", major, "专业");
        validateDictItem("grade", grade, "年级");

        userMapper.update(
                null,
                Wrappers.<SysUser>lambdaUpdate()
                        .eq(SysUser::getId, user.getId())
                        .set(SysUser::getRealName, request.getRealName().trim())
                        .set(SysUser::getMajor, major)
                        .set(SysUser::getGrade, grade));
        return toVo(findUser(userId));
    }

    @Override
    public PageResult<UserSummaryVO> pageUsers(
            String keyword, long pageNum, long pageSize, boolean includeDeleted) {
        String value = StringUtils.hasText(keyword) ? keyword.trim() : null;
        Page<SysUser> page;
        if (includeDeleted) {
            // 含已删除账号：手写 SQL 不过滤 deleted，才能把 deleted 字段带回前端做区分展示
            page = userMapper.selectPageIncludeDeleted(new Page<>(pageNum, pageSize), value);
        } else {
            LambdaQueryWrapper<SysUser> query =
                    Wrappers.<SysUser>lambdaQuery().orderByAsc(SysUser::getId);
            if (value != null) {
                query.and(
                        w ->
                                w.like(SysUser::getUsername, value)
                                        .or()
                                        .like(SysUser::getRealName, value));
            }
            page = userMapper.selectPage(new Page<>(pageNum, pageSize), query);
        }
        List<SysUser> users = page.getRecords();
        if (users.isEmpty()) {
            return new PageResult<>(page.getTotal(), List.of());
        }
        Map<Long, List<String>> roleCodesByUser =
                loadRoleCodesByUser(users.stream().map(SysUser::getId).toList());
        List<UserSummaryVO> records =
                users.stream()
                        .map(
                                user ->
                                        toSummary(
                                                user,
                                                roleCodesByUser.getOrDefault(
                                                        user.getId(), List.of())))
                        .toList();
        return new PageResult<>(page.getTotal(), records);
    }

    @Override
    @Transactional
    public UserSummaryVO createUser(UserCreateRequest request) {
        String username = request.getUsername().trim();
        String major = normalize(request.getMajor());
        String grade = normalize(request.getGrade());
        validateDictItem("major", major, "专业");
        validateDictItem("grade", grade, "年级");
        PasswordPolicy.validate(request.getPassword());

        SysUser user = new SysUser();
        user.setUsername(username);
        user.setPassword(passwordEncoder.encode(request.getPassword()));
        user.setRealName(request.getRealName().trim());
        user.setMajor(major);
        user.setGrade(grade);
        user.setPhone(normalize(request.getPhone()));
        user.setEmail(normalize(request.getEmail()));
        try {
            userMapper.insert(user);
        } catch (DuplicateKeyException e) {
            // 逻辑删除只是把 deleted 置 1，唯一键仍占用着原登录名/手机号/邮箱：
            // 区分「被已删除账号占用」与「被在用账号占用」，前者引导管理员走恢复接口
            if (findRemovedAccount(username, user.getPhone(), user.getEmail()) != null) {
                throw new BizException(
                        ResultCode.BAD_REQUEST, "登录名 " + username + " 已被已删除用户占用，可调用恢复接口或改用其它登录名");
            }
            throw new BizException(ResultCode.BAD_REQUEST, "登录名已存在：" + username);
        }

        List<String> roleCodes = request.getRoles();
        List<Role> roles =
                roleCodes == null || roleCodes.isEmpty()
                        ? List.of(Role.STUDENT)
                        : parseRoleCodes(roleCodes);
        rbacService.replaceUserRoles(user.getId(), roles);
        return toSummary(userMapper.selectById(user.getId()), roleNames(roles));
    }

    @Override
    @Transactional
    public UserSummaryVO updateUser(Long userId, UserAdminUpdateRequest request) {
        SysUser user = findUser(userId);
        String major = normalize(request.getMajor());
        String grade = normalize(request.getGrade());
        validateDictItem("major", major, "专业");
        validateDictItem("grade", grade, "年级");

        userMapper.update(
                null,
                Wrappers.<SysUser>lambdaUpdate()
                        .eq(SysUser::getId, user.getId())
                        .set(SysUser::getRealName, request.getRealName().trim())
                        .set(SysUser::getMajor, major)
                        .set(SysUser::getGrade, grade)
                        .set(SysUser::getPhone, normalize(request.getPhone()))
                        .set(SysUser::getEmail, normalize(request.getEmail())));
        return toSummary(findUser(userId), roleNames(rbacService.listRoles(userId)));
    }

    @Override
    @Transactional
    public void resetPasswordByAdmin(Long userId, String newPassword, Long operatorId) {
        SysUser user = findUser(userId);
        PasswordPolicy.validate(newPassword);
        userMapper.update(
                null,
                Wrappers.<SysUser>lambdaUpdate()
                        .eq(SysUser::getId, user.getId())
                        .set(SysUser::getPassword, passwordEncoder.encode(newPassword))
                        // 令牌版本 +1：该用户已签发的旧 JWT 立即失效
                        .set(
                                SysUser::getTokenVersion,
                                user.getTokenVersion() == null ? 1 : user.getTokenVersion() + 1));
    }

    @Override
    @Transactional
    public void updateUserRoles(Long userId, List<String> roles, Long operatorId) {
        SysUser user = findUser(userId);
        if (operatorId != null && operatorId.equals(userId)) {
            throw new BizException(ResultCode.BAD_REQUEST, "不能调整自己的角色，请由其他管理员操作");
        }
        if (roles == null || roles.isEmpty()) {
            throw new BizException(ResultCode.BAD_REQUEST, "至少保留一个角色");
        }
        rbacService.replaceUserRoles(user.getId(), parseRoleCodes(roles));
    }

    @Override
    @Transactional
    public void deleteUser(Long userId, Long operatorId) {
        SysUser user = findUser(userId);
        if (operatorId != null && operatorId.equals(userId)) {
            throw new BizException(ResultCode.BAD_REQUEST, "不能删除当前登录账号");
        }
        // 先清理授权关系，避免逻辑删除后仍残留角色与个性化权限
        userRoleMapper.delete(
                Wrappers.<SysUserRole>lambdaQuery().eq(SysUserRole::getUserId, user.getId()));
        userPermissionMapper.delete(
                Wrappers.<SysUserPermission>lambdaQuery()
                        .eq(SysUserPermission::getUserId, user.getId()));
        userMapper.deleteById(user.getId());
    }

    @Override
    @Transactional
    public void restoreUser(Long userId) {
        int affected = userId == null ? 0 : userMapper.restoreById(userId);
        if (affected == 0) {
            throw new BizException(ResultCode.NOT_FOUND, "用户不存在或未被删除：" + userId);
        }
        // 删除时已物理清除 sys_user_role，原角色组合无法还原：按最小权限恢复为 STUDENT，
        // 教师 / 管理员角色需管理员在「分配角色」中重新授予（取舍见 UserService#restoreUser）
        rbacService.replaceUserRoles(userId, List.of(Role.STUDENT));
        log.info("已恢复逻辑删除用户: userId={}, 角色重置为 STUDENT", userId);
    }

    private SysUser findUser(Long userId) {
        SysUser user = userId == null ? null : userMapper.selectById(userId);
        if (user == null) {
            throw new BizException(ResultCode.NOT_FOUND, "用户不存在");
        }
        return user;
    }

    /**
     * 查找占用登录名 / 手机号 / 邮箱的「已删除」账号（唯一键冲突后用于提示恢复）
     *
     * @return 命中的已删除账号；三者都不命中（说明冲突方是在用账号）时返回 null
     */
    private SysUser findRemovedAccount(String username, String phone, String email) {
        List<SysUser> candidates = new ArrayList<>();
        candidates.add(userMapper.selectByUsernameIncludeDeleted(username));
        if (phone != null) {
            candidates.add(userMapper.selectByPhoneIncludeDeleted(phone));
        }
        if (email != null) {
            candidates.add(userMapper.selectByEmailIncludeDeleted(email));
        }
        return candidates.stream()
                .filter(Objects::nonNull)
                .filter(user -> user.getDeleted() != null && user.getDeleted() == 1)
                .findFirst()
                .orElse(null);
    }

    private String normalize(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    private void validateDictItem(String dictType, String value, String label) {
        if (value == null) {
            return;
        }
        List<DictItemVO> items = dictService.listItems(dictType);
        boolean valid = items.stream().anyMatch(item -> item.getValue().equals(value));
        if (!valid) {
            throw new BizException(ResultCode.BAD_REQUEST, label + "取值不合法：" + value);
        }
    }

    /** 角色码 → 枚举（去重；非法角色码抛参数错误） */
    private List<Role> parseRoleCodes(List<String> roleCodes) {
        List<Role> roles = new ArrayList<>();
        for (String roleCode : new LinkedHashSet<>(roleCodes)) {
            String value = roleCode == null ? "" : roleCode.trim();
            try {
                roles.add(Role.valueOf(value.toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException e) {
                throw new BizException(ResultCode.BAD_REQUEST, "角色码不合法：" + roleCode);
            }
        }
        return roles;
    }

    private List<String> roleNames(List<Role> roles) {
        return roles.stream().map(Enum::name).toList();
    }

    /** 批量查询用户角色码：userId → 角色码列表（按角色 id 升序） */
    private Map<Long, List<String>> loadRoleCodesByUser(List<Long> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, List<Long>> roleIdsByUser =
                userRoleMapper
                        .selectList(
                                Wrappers.<SysUserRole>lambdaQuery()
                                        .in(SysUserRole::getUserId, userIds))
                        .stream()
                        .collect(
                                Collectors.groupingBy(
                                        SysUserRole::getUserId,
                                        Collectors.mapping(
                                                SysUserRole::getRoleId, Collectors.toList())));
        List<Long> roleIds =
                roleIdsByUser.values().stream().flatMap(List::stream).distinct().sorted().toList();
        if (roleIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, SysRole> roleById =
                roleMapper.selectBatchIds(roleIds).stream()
                        .collect(Collectors.toMap(SysRole::getId, role -> role));
        Map<Long, List<String>> result = new LinkedHashMap<>();
        roleIdsByUser.forEach(
                (userId, ownedRoleIds) ->
                        result.put(
                                userId,
                                ownedRoleIds.stream()
                                        .distinct()
                                        .sorted()
                                        .map(roleById::get)
                                        .filter(Objects::nonNull)
                                        .map(SysRole::getRoleCode)
                                        .toList()));
        return result;
    }

    private UserProfileVO toVo(SysUser user) {
        return UserProfileVO.builder()
                .id(user.getId())
                .username(user.getUsername())
                .realName(user.getRealName())
                .major(user.getMajor())
                .grade(user.getGrade())
                .phoneMasked(
                        StringUtils.hasText(user.getPhone())
                                ? MaskUtil.maskPhone(user.getPhone())
                                : null)
                .emailMasked(
                        StringUtils.hasText(user.getEmail())
                                ? MaskUtil.maskEmail(user.getEmail())
                                : null)
                .createdAt(user.getCreatedAt())
                .build();
    }

    private UserSummaryVO toSummary(SysUser user, List<String> roles) {
        return UserSummaryVO.builder()
                .id(user.getId())
                .username(user.getUsername())
                .realName(user.getRealName())
                .major(user.getMajor())
                .grade(user.getGrade())
                .phoneMasked(
                        StringUtils.hasText(user.getPhone())
                                ? MaskUtil.maskPhone(user.getPhone())
                                : null)
                .emailMasked(
                        StringUtils.hasText(user.getEmail())
                                ? MaskUtil.maskEmail(user.getEmail())
                                : null)
                .roles(roles)
                .createdAt(user.getCreatedAt())
                .deleted(user.getDeleted() != null && user.getDeleted() != 0)
                .build();
    }
}
