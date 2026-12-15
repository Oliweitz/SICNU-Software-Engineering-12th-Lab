package com.example.module.user.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.common.BizException;
import com.example.common.PageResult;
import com.example.common.ResultCode;
import com.example.common.enums.Role;
import com.example.module.user.dto.PermissionVO;
import com.example.module.user.dto.RolePermissionVO;
import com.example.module.user.dto.UserAuthorityVO;
import com.example.module.user.dto.UserPermissionDetailVO;
import com.example.module.user.dto.UserPermissionItemVO;
import com.example.module.user.dto.UserPermissionOverrideRequest;
import com.example.module.user.dto.UserPermissionSummaryVO;
import com.example.module.user.entity.SysPermission;
import com.example.module.user.entity.SysRole;
import com.example.module.user.entity.SysRolePermission;
import com.example.module.user.entity.SysUser;
import com.example.module.user.entity.SysUserPermission;
import com.example.module.user.entity.SysUserRole;
import com.example.module.user.mapper.SysPermissionMapper;
import com.example.module.user.mapper.SysRoleMapper;
import com.example.module.user.mapper.SysRolePermissionMapper;
import com.example.module.user.mapper.SysUserPermissionMapper;
import com.example.module.user.mapper.SysUserRoleMapper;
import com.example.module.user.mapper.UserMapper;
import com.example.module.user.service.PermissionOverrideResolver;
import com.example.module.user.service.RbacService;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * RBAC 授权实现
 *
 * <p>读取链路：用户 → sys_user_role → sys_role → sys_role_permission → sys_permission， 再叠加用户级覆盖
 * sys_user_permission：
 *
 * <pre>有效权限 =（所属角色的权限并集 ∪ GRANT）− DENY</pre>
 *
 * <p>数据量在校内规模（用户 10^3、权限点 &lt; 100），不做缓存，保证授权变更即时生效。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RbacServiceImpl implements RbacService {

    private final SysUserRoleMapper userRoleMapper;
    private final SysRoleMapper roleMapper;
    private final SysRolePermissionMapper rolePermissionMapper;
    private final SysPermissionMapper permissionMapper;
    private final SysUserPermissionMapper userPermissionMapper;
    private final UserMapper userMapper;

    @Override
    public List<Role> listRoles(Long userId) {
        if (userId == null) {
            return List.of();
        }
        List<Long> roleIds = listRoleIds(userId);
        if (roleIds.isEmpty()) {
            return List.of();
        }
        return roleMapper
                .selectList(
                        Wrappers.<SysRole>lambdaQuery()
                                .in(SysRole::getId, roleIds)
                                .orderByAsc(SysRole::getId))
                .stream()
                .map(SysRole::getRoleCode)
                .map(this::parseRole)
                .filter(Objects::nonNull)
                .toList();
    }

    @Override
    public List<String> listPermissionCodes(Long userId) {
        if (userId == null) {
            return List.of();
        }
        Set<Long> effective =
                PermissionOverrideResolver.resolve(
                        listRolePermissionIds(listRoleIds(userId)), listUserOverrides(userId));
        if (effective.isEmpty()) {
            return List.of();
        }
        return permissionMapper
                .selectList(
                        Wrappers.<SysPermission>lambdaQuery()
                                .in(SysPermission::getId, effective)
                                .orderByAsc(SysPermission::getSortNo)
                                .orderByAsc(SysPermission::getId))
                .stream()
                .map(SysPermission::getPermCode)
                .distinct()
                .toList();
    }

    @Override
    public UserAuthorityVO loadAuthority(SysUser user) {
        // 令牌有效期 24h：每次请求回查用户，逻辑删除/停用的账号立即失效
        SysUser current = user.getId() == null ? null : userMapper.selectById(user.getId());
        if (current == null) {
            throw new BizException(ResultCode.UNAUTHORIZED, "用户不存在或已停用");
        }
        List<Role> roles = listRoles(current.getId());
        return UserAuthorityVO.builder()
                .userId(current.getId())
                .username(current.getUsername())
                .realName(current.getRealName())
                .roles(roles.stream().map(Enum::name).toList())
                .permissions(listPermissionCodes(current.getId()))
                .tokenVersion(current.getTokenVersion() == null ? 0 : current.getTokenVersion())
                .build();
    }

    @Override
    public List<PermissionVO> listAllPermissions() {
        return permissionMapper
                .selectList(
                        Wrappers.<SysPermission>lambdaQuery().orderByAsc(SysPermission::getSortNo))
                .stream()
                .map(
                        p ->
                                PermissionVO.builder()
                                        .id(p.getId())
                                        .permCode(p.getPermCode())
                                        .permName(p.getPermName())
                                        .module(p.getModule())
                                        .permType(p.getPermType())
                                        .sortNo(p.getSortNo())
                                        .build())
                .toList();
    }

    @Override
    public List<RolePermissionVO> listRolePermissions() {
        List<SysRole> roles =
                roleMapper.selectList(Wrappers.<SysRole>lambdaQuery().orderByAsc(SysRole::getId));
        List<SysRolePermission> all = rolePermissionMapper.selectList(null);
        Map<Long, List<Long>> byRole =
                all.stream()
                        .collect(
                                Collectors.groupingBy(
                                        SysRolePermission::getRoleId,
                                        Collectors.mapping(
                                                SysRolePermission::getPermissionId,
                                                Collectors.toList())));
        return roles.stream()
                .map(
                        r ->
                                new RolePermissionVO(
                                        r.getRoleCode(),
                                        r.getRoleName(),
                                        byRole.getOrDefault(r.getId(), List.of())))
                .toList();
    }

    @Override
    @Transactional
    public void replaceRolePermissions(Role role, List<Long> permissionIds) {
        SysRole target =
                roleMapper.selectOne(
                        Wrappers.<SysRole>lambdaQuery().eq(SysRole::getRoleCode, role.name()));
        if (target == null) {
            throw new BizException(ResultCode.NOT_FOUND, "角色不存在：" + role.name());
        }

        List<Long> distinctIds =
                permissionIds == null
                        ? List.of()
                        : new ArrayList<>(new LinkedHashSet<>(permissionIds));
        if (!distinctIds.isEmpty()) {
            Long exists =
                    permissionMapper.selectCount(
                            Wrappers.<SysPermission>lambdaQuery()
                                    .in(SysPermission::getId, distinctIds));
            if (exists == null || exists != distinctIds.size()) {
                throw new BizException(ResultCode.BAD_REQUEST, "存在不存在的权限点 id");
            }
        }

        rolePermissionMapper.delete(
                Wrappers.<SysRolePermission>lambdaQuery()
                        .eq(SysRolePermission::getRoleId, target.getId()));
        for (Long permissionId : distinctIds) {
            SysRolePermission relation = new SysRolePermission();
            relation.setRoleId(target.getId());
            relation.setPermissionId(permissionId);
            rolePermissionMapper.insert(relation);
        }
        log.info("角色权限已更新: role={}, permissions={}", role, Set.copyOf(distinctIds));
    }

    @Override
    @Transactional
    public void assignRole(Long userId, Role role) {
        SysRole target =
                roleMapper.selectOne(
                        Wrappers.<SysRole>lambdaQuery().eq(SysRole::getRoleCode, role.name()));
        if (target == null) {
            throw new BizException(ResultCode.NOT_FOUND, "角色不存在：" + role.name());
        }
        Long exists =
                userRoleMapper.selectCount(
                        Wrappers.<SysUserRole>lambdaQuery()
                                .eq(SysUserRole::getUserId, userId)
                                .eq(SysUserRole::getRoleId, target.getId()));
        if (exists != null && exists > 0) {
            return;
        }
        SysUserRole relation = new SysUserRole();
        relation.setUserId(userId);
        relation.setRoleId(target.getId());
        userRoleMapper.insert(relation);
    }

    @Override
    @Transactional
    public void replaceUserRoles(Long userId, List<Role> roles) {
        List<Role> distinctRoles =
                roles == null
                        ? List.of()
                        : new ArrayList<>(
                                new LinkedHashSet<>(
                                        roles.stream().filter(Objects::nonNull).toList()));

        // 先整体校验角色存在，再删旧关系，避免非法角色码导致半套授权
        Map<String, SysRole> roleByCode = new LinkedHashMap<>();
        if (!distinctRoles.isEmpty()) {
            roleMapper
                    .selectList(
                            Wrappers.<SysRole>lambdaQuery()
                                    .in(
                                            SysRole::getRoleCode,
                                            distinctRoles.stream().map(Enum::name).toList()))
                    .forEach(role -> roleByCode.put(role.getRoleCode(), role));
        }
        for (Role role : distinctRoles) {
            if (!roleByCode.containsKey(role.name())) {
                throw new BizException(ResultCode.BAD_REQUEST, "角色码不合法：" + role.name());
            }
        }

        userRoleMapper.delete(
                Wrappers.<SysUserRole>lambdaQuery().eq(SysUserRole::getUserId, userId));
        for (Role role : distinctRoles) {
            SysUserRole relation = new SysUserRole();
            relation.setUserId(userId);
            relation.setRoleId(roleByCode.get(role.name()).getId());
            userRoleMapper.insert(relation);
        }
        log.info("用户角色已更新: userId={}, roles={}", userId, distinctRoles);
    }

    @Override
    public PageResult<UserPermissionSummaryVO> pageUserAuthorities(
            String keyword, long pageNum, long pageSize, boolean includeDeleted) {
        String value = StringUtils.hasText(keyword) ? keyword.trim() : null;
        Page<SysUser> page;
        if (includeDeleted) {
            // 手写 SQL 不过滤 deleted：已删除账号同样展示（角色/权限摘要为空）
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

        List<Long> userIds = users.stream().map(SysUser::getId).toList();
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
        Set<Long> roleIds =
                roleIdsByUser.values().stream().flatMap(List::stream).collect(Collectors.toSet());
        Map<Long, SysRole> roleById =
                roleIds.isEmpty()
                        ? Map.of()
                        : roleMapper.selectBatchIds(roleIds).stream()
                                .collect(Collectors.toMap(SysRole::getId, Function.identity()));
        Map<Long, Set<Long>> permissionIdsByRole = loadPermissionIdsByRole(roleIds);
        Map<Long, Map<Long, String>> overridesByUser = loadOverridesByUsers(userIds);
        Set<Long> activePermissionIds = loadActivePermissionIds();

        List<UserPermissionSummaryVO> records =
                users.stream()
                        .map(
                                user -> {
                                    List<Long> userRoleIds =
                                            roleIdsByUser
                                                    .getOrDefault(user.getId(), List.of())
                                                    .stream()
                                                    .sorted()
                                                    .toList();
                                    Set<Long> base =
                                            unionRolePermissionIds(
                                                    userRoleIds, permissionIdsByRole);
                                    base.retainAll(activePermissionIds);
                                    Map<Long, String> overrides =
                                            activeOverrides(
                                                    overridesByUser.getOrDefault(
                                                            user.getId(), Map.of()),
                                                    activePermissionIds);
                                    Set<Long> effective =
                                            PermissionOverrideResolver.resolve(base, overrides);
                                    List<String> roles =
                                            userRoleIds.stream()
                                                    .map(roleById::get)
                                                    .filter(Objects::nonNull)
                                                    .map(SysRole::getRoleCode)
                                                    .distinct()
                                                    .toList();
                                    return UserPermissionSummaryVO.builder()
                                            .userId(user.getId())
                                            .username(user.getUsername())
                                            .realName(user.getRealName())
                                            .roles(roles)
                                            .rolePermissionCount(base.size())
                                            .permissionCount(effective.size())
                                            .grantCount(
                                                    countEffect(
                                                            overrides,
                                                            PermissionOverrideResolver.GRANT))
                                            .denyCount(
                                                    countEffect(
                                                            overrides,
                                                            PermissionOverrideResolver.DENY))
                                            .deleted(
                                                    user.getDeleted() != null
                                                            && user.getDeleted() != 0)
                                            .build();
                                })
                        .toList();
        return new PageResult<>(page.getTotal(), records);
    }

    @Override
    public UserPermissionDetailVO getUserPermissionDetail(Long userId) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw new BizException(ResultCode.NOT_FOUND, "用户不存在：" + userId);
        }
        List<SysPermission> permissions =
                permissionMapper.selectList(
                        Wrappers.<SysPermission>lambdaQuery()
                                .orderByAsc(SysPermission::getSortNo)
                                .orderByAsc(SysPermission::getId));
        Set<Long> activePermissionIds =
                permissions.stream().map(SysPermission::getId).collect(Collectors.toSet());
        Set<Long> base = listRolePermissionIds(listRoleIds(userId));
        base.retainAll(activePermissionIds);
        Map<Long, String> overrides =
                activeOverrides(listUserOverrides(userId), activePermissionIds);

        List<UserPermissionItemVO> items =
                permissions.stream()
                        .map(
                                p -> {
                                    boolean roleGranted = base.contains(p.getId());
                                    String effect = overrides.get(p.getId());
                                    boolean effective =
                                            roleGranted
                                                    ? !PermissionOverrideResolver.DENY.equals(
                                                            effect)
                                                    : PermissionOverrideResolver.GRANT.equals(
                                                            effect);
                                    return UserPermissionItemVO.builder()
                                            .id(p.getId())
                                            .permCode(p.getPermCode())
                                            .permName(p.getPermName())
                                            .module(p.getModule())
                                            .permType(p.getPermType())
                                            .sortNo(p.getSortNo())
                                            .roleGranted(roleGranted)
                                            .effect(effect)
                                            .effective(effective)
                                            .build();
                                })
                        .toList();
        return UserPermissionDetailVO.builder()
                .userId(user.getId())
                .username(user.getUsername())
                .realName(user.getRealName())
                .roles(listRoles(userId).stream().map(Enum::name).toList())
                .rolePermissionCount(base.size())
                .permissionCount(PermissionOverrideResolver.resolve(base, overrides).size())
                .grantCount(countEffect(overrides, PermissionOverrideResolver.GRANT))
                .denyCount(countEffect(overrides, PermissionOverrideResolver.DENY))
                .permissions(items)
                .build();
    }

    @Override
    @Transactional
    public void replaceUserPermissionOverrides(
            Long userId, List<UserPermissionOverrideRequest.Item> overrides, Long operatorId) {
        SysUser target = userMapper.selectById(userId);
        if (target == null) {
            throw new BizException(ResultCode.NOT_FOUND, "用户不存在：" + userId);
        }
        if (operatorId == null) {
            throw new BizException(ResultCode.UNAUTHORIZED, "未登录");
        }
        // 防止管理员误操作把自己锁死：调整自己的权限必须由另一名管理员完成
        if (operatorId.equals(userId)) {
            throw new BizException(ResultCode.BAD_REQUEST, "不能调整自己的权限，请由其他管理员操作");
        }

        Map<Long, String> desired = normalizeOverrides(overrides);
        if (!desired.isEmpty()) {
            Long exists =
                    permissionMapper.selectCount(
                            Wrappers.<SysPermission>lambdaQuery()
                                    .in(SysPermission::getId, desired.keySet()));
            if (exists == null || exists != desired.size()) {
                throw new BizException(ResultCode.BAD_REQUEST, "存在不存在的权限点 id");
            }
        }

        // 差量更新：保留未变化覆盖的 created_at，只删除取消项、新增新增项、更新效果变更项
        Map<Long, String> existing = listUserOverrides(userId);
        Set<Long> removed = new HashSet<>(existing.keySet());
        removed.removeAll(desired.keySet());
        if (!removed.isEmpty()) {
            userPermissionMapper.delete(
                    Wrappers.<SysUserPermission>lambdaQuery()
                            .eq(SysUserPermission::getUserId, userId)
                            .in(SysUserPermission::getPermissionId, removed));
        }
        for (Map.Entry<Long, String> entry : desired.entrySet()) {
            String previous = existing.get(entry.getKey());
            if (previous == null) {
                SysUserPermission relation = new SysUserPermission();
                relation.setUserId(userId);
                relation.setPermissionId(entry.getKey());
                relation.setEffect(entry.getValue());
                userPermissionMapper.insert(relation);
            } else if (!previous.equals(entry.getValue())) {
                userPermissionMapper.update(
                        null,
                        Wrappers.<SysUserPermission>lambdaUpdate()
                                .eq(SysUserPermission::getUserId, userId)
                                .eq(SysUserPermission::getPermissionId, entry.getKey())
                                .set(SysUserPermission::getEffect, entry.getValue()));
            }
        }
        log.info(
                "用户权限覆盖已更新: operatorId={}, target={}(id={}), grants={}, denies={}, overrides={}",
                operatorId,
                target.getUsername(),
                userId,
                countEffect(desired, PermissionOverrideResolver.GRANT),
                countEffect(desired, PermissionOverrideResolver.DENY),
                desired);
    }

    /** 校验并规范化覆盖列表：同一权限点只允许一条，效果只能是 GRANT / DENY */
    private Map<Long, String> normalizeOverrides(
            List<UserPermissionOverrideRequest.Item> overrides) {
        Map<Long, String> desired = new LinkedHashMap<>();
        if (overrides == null) {
            return desired;
        }
        for (UserPermissionOverrideRequest.Item item : overrides) {
            if (item == null || item.getPermissionId() == null) {
                throw new BizException(ResultCode.BAD_REQUEST, "权限点 id 不能为空");
            }
            String effect = item.getEffect() == null ? null : item.getEffect().trim();
            if (!PermissionOverrideResolver.isValidEffect(effect)) {
                throw new BizException(
                        ResultCode.BAD_REQUEST, "覆盖效果只能是 GRANT 或 DENY：" + item.getEffect());
            }
            if (desired.putIfAbsent(item.getPermissionId(), effect) != null) {
                throw new BizException(ResultCode.BAD_REQUEST, "权限点重复：" + item.getPermissionId());
            }
        }
        return desired;
    }

    private List<Long> listRoleIds(Long userId) {
        return userRoleMapper
                .selectList(Wrappers.<SysUserRole>lambdaQuery().eq(SysUserRole::getUserId, userId))
                .stream()
                .map(SysUserRole::getRoleId)
                .distinct()
                .toList();
    }

    /** 角色基线权限点 id 集合（新建集合，调用方可安全 retainAll） */
    private Set<Long> listRolePermissionIds(List<Long> roleIds) {
        if (roleIds == null || roleIds.isEmpty()) {
            return new HashSet<>();
        }
        return rolePermissionMapper
                .selectList(
                        Wrappers.<SysRolePermission>lambdaQuery()
                                .in(SysRolePermission::getRoleId, roleIds))
                .stream()
                .map(SysRolePermission::getPermissionId)
                .collect(Collectors.toCollection(HashSet::new));
    }

    private Map<Long, Set<Long>> loadPermissionIdsByRole(Collection<Long> roleIds) {
        if (roleIds == null || roleIds.isEmpty()) {
            return Map.of();
        }
        return rolePermissionMapper
                .selectList(
                        Wrappers.<SysRolePermission>lambdaQuery()
                                .in(SysRolePermission::getRoleId, roleIds))
                .stream()
                .collect(
                        Collectors.groupingBy(
                                SysRolePermission::getRoleId,
                                Collectors.mapping(
                                        SysRolePermission::getPermissionId, Collectors.toSet())));
    }

    private Set<Long> unionRolePermissionIds(
            List<Long> roleIds, Map<Long, Set<Long>> permissionIdsByRole) {
        Set<Long> result = new HashSet<>();
        for (Long roleId : roleIds) {
            result.addAll(permissionIdsByRole.getOrDefault(roleId, Set.of()));
        }
        return result;
    }

    /** 某用户的覆盖（permissionId → effect）；无覆盖返回空 Map */
    private Map<Long, String> listUserOverrides(Long userId) {
        if (userId == null) {
            return Map.of();
        }
        return userPermissionMapper
                .selectList(
                        Wrappers.<SysUserPermission>lambdaQuery()
                                .eq(SysUserPermission::getUserId, userId))
                .stream()
                .collect(
                        Collectors.toMap(
                                SysUserPermission::getPermissionId, SysUserPermission::getEffect));
    }

    private Map<Long, Map<Long, String>> loadOverridesByUsers(Collection<Long> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            return Map.of();
        }
        return userPermissionMapper
                .selectList(
                        Wrappers.<SysUserPermission>lambdaQuery()
                                .in(SysUserPermission::getUserId, userIds))
                .stream()
                .collect(
                        Collectors.groupingBy(
                                SysUserPermission::getUserId,
                                Collectors.toMap(
                                        SysUserPermission::getPermissionId,
                                        SysUserPermission::getEffect)));
    }

    private Set<Long> loadActivePermissionIds() {
        return permissionMapper
                .selectList(Wrappers.<SysPermission>lambdaQuery().select(SysPermission::getId))
                .stream()
                .map(SysPermission::getId)
                .collect(Collectors.toSet());
    }

    /** 过滤掉指向已删除权限点的历史覆盖，避免统计口径与权限点列表不一致 */
    private static Map<Long, String> activeOverrides(
            Map<Long, String> overrides, Set<Long> activePermissionIds) {
        Map<Long, String> active = new LinkedHashMap<>();
        overrides.forEach(
                (permissionId, effect) -> {
                    if (activePermissionIds.contains(permissionId)) {
                        active.put(permissionId, effect);
                    }
                });
        return active;
    }

    private static int countEffect(Map<Long, String> overrides, String effect) {
        return (int) overrides.values().stream().filter(effect::equals).count();
    }

    private Role parseRole(String roleCode) {
        try {
            return Role.valueOf(roleCode);
        } catch (IllegalArgumentException e) {
            log.warn("sys_role 存在未在 Role 枚举登记的取值: {}", roleCode);
            return null;
        }
    }
}
