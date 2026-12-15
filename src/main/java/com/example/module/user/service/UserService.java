package com.example.module.user.service;

import com.example.common.PageResult;
import com.example.module.user.dto.UserAdminUpdateRequest;
import com.example.module.user.dto.UserCreateRequest;
import com.example.module.user.dto.UserProfileUpdateRequest;
import com.example.module.user.dto.UserProfileVO;
import com.example.module.user.dto.UserSummaryVO;
import java.util.List;

/**
 * 用户服务
 *
 * <p>个人资料自助维护（UC-S01）与管理员用户管理（UC-A01）共用本服务；管理员方法要求 {@code user:manage} 权限， 并由 Controller 传入操作者
 * id，用于「不能操作自己」等约束。
 */
public interface UserService {

    /** 查询个人资料（手机号 / 邮箱脱敏） */
    UserProfileVO getProfile(Long userId);

    /** 修改真实姓名、专业、年级（专业 / 年级须为字典启用项） */
    UserProfileVO updateProfile(Long userId, UserProfileUpdateRequest request);

    /**
     * 管理员分页查询用户（登录名 / 真实姓名模糊搜索，附带角色码列表）
     *
     * @param includeDeleted 是否同时返回已逻辑删除的账号（默认 false，仅看在用账号）
     */
    PageResult<UserSummaryVO> pageUsers(
            String keyword, long pageNum, long pageSize, boolean includeDeleted);

    /** 管理员新建用户（密码 BCrypt 存储，角色为空时默认 STUDENT） */
    UserSummaryVO createUser(UserCreateRequest request);

    /** 管理员修改用户资料（登录名不可变更，专业 / 年级须为字典启用项） */
    UserSummaryVO updateUser(Long userId, UserAdminUpdateRequest request);

    /** 管理员重置用户密码（重置后令 token_version +1，旧令牌立即失效） */
    void resetPasswordByAdmin(Long userId, String newPassword, Long operatorId);

    /** 管理员整体替换用户角色（不允许调整操作者自己的角色） */
    void updateUserRoles(Long userId, List<String> roles, Long operatorId);

    /** 管理员删除用户（逻辑删除，同时清理角色与权限覆盖关系；不允许删除自己） */
    void deleteUser(Long userId, Long operatorId);

    /**
     * 管理员恢复一个已逻辑删除的用户
     *
     * <p>只允许恢复 {@code deleted = 1} 的账号；恢复后该用户可以重新登录。
     *
     * <p><b>角色关系取舍</b>：{@link #deleteUser} 在删除时物理清除了 {@code sys_user_role} 与 {@code
     * sys_user_permission}，被清掉的角色组合无法自动还原。恢复时统一按最小权限恢复为 {@code
     * STUDENT}，个性化权限覆盖一律不恢复（避免把管理员越权授权「复活」）；若该账号原本是教师或管理员， 需管理员在「分配角色」中重新授予。
     *
     * @param userId 目标用户 id
     */
    void restoreUser(Long userId);
}
