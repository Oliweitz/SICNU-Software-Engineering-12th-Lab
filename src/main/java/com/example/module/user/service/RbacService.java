package com.example.module.user.service;

import com.example.common.PageResult;
import com.example.common.enums.Role;
import com.example.module.user.dto.PermissionVO;
import com.example.module.user.dto.RolePermissionVO;
import com.example.module.user.dto.UserAuthorityVO;
import com.example.module.user.dto.UserPermissionDetailVO;
import com.example.module.user.dto.UserPermissionOverrideRequest;
import com.example.module.user.dto.UserPermissionSummaryVO;
import com.example.module.user.entity.SysUser;
import java.util.List;

/**
 * RBAC 授权查询与维护（见 docs/技术方案.md §7 与 docs/init.sql 七、7.6）
 *
 * <p>读取路径：用户 → sys_user_role → sys_role → sys_role_permission → sys_permission；
 * 鉴权只认权限码，业务代码不得硬编码角色判断。
 */
public interface RbacService {

    /** 用户当前的角色枚举列表（无角色返回空列表） */
    List<Role> listRoles(Long userId);

    /** 用户当前持有的权限码列表（去重、按权限点 id 升序） */
    List<String> listPermissionCodes(Long userId);

    /** 组装登录/鉴权所需的身份与授权视图 */
    UserAuthorityVO loadAuthority(SysUser user);

    /** 全部权限点（管理界面授权勾选的数据源） */
    List<PermissionVO> listAllPermissions();

    /** 各角色当前持有的权限点（管理界面回显） */
    List<RolePermissionVO> listRolePermissions();

    /** 整体覆盖某角色的权限点集合（管理员操作，事务内先删后插） */
    void replaceRolePermissions(Role role, List<Long> permissionIds);

    /**
     * 给用户追加一个角色（幂等；已持有该角色时不重复插入）
     *
     * <p>注册默认分配 STUDENT，演示账号初始化按角色写入。
     */
    void assignRole(Long userId, Role role);

    /**
     * 整体替换某用户的角色集合（管理员操作，事务内先删后插）
     *
     * <p>角色码去重后逐条写入；含未在 sys_role 登记的角色时抛参数错误，避免出现半套授权。
     */
    void replaceUserRoles(Long userId, List<Role> roles);

    /**
     * 管理员分页查询用户及其授权摘要（角色、有效权限数、覆盖数）
     *
     * @param keyword 登录名 / 真实姓名模糊搜索，可为空
     * @param includeDeleted 是否同时返回已逻辑删除的账号（默认 false）；已删除账号的角色关系已被清理， 摘要中的角色与权限数通常为 0
     */
    PageResult<UserPermissionSummaryVO> pageUserAuthorities(
            String keyword, long pageNum, long pageSize, boolean includeDeleted);

    /** 管理员查看某用户逐权限点的角色基线、用户覆盖与最终结果 */
    UserPermissionDetailVO getUserPermissionDetail(Long userId);

    /**
     * 整体替换某用户的个性化权限覆盖（管理员操作，事务内先删后插）
     *
     * <p>列表为空表示清空全部覆盖、恢复「继承角色」；不能调整操作者自己的权限， 避免管理员误操作把自己锁死。
     */
    void replaceUserPermissionOverrides(
            Long userId, List<UserPermissionOverrideRequest.Item> overrides, Long operatorId);
}
