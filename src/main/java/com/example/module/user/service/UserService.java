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

    /** 管理员分页查询用户（登录名 / 真实姓名模糊搜索，附带角色码列表） */
    PageResult<UserSummaryVO> pageUsers(String keyword, long pageNum, long pageSize);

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
}
