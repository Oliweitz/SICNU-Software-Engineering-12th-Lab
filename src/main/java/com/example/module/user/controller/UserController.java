package com.example.module.user.controller;

import com.example.common.BizException;
import com.example.common.PageResult;
import com.example.common.Result;
import com.example.common.ResultCode;
import com.example.module.user.dto.AdminPasswordResetRequest;
import com.example.module.user.dto.UserAdminUpdateRequest;
import com.example.module.user.dto.UserCreateRequest;
import com.example.module.user.dto.UserProfileUpdateRequest;
import com.example.module.user.dto.UserProfileVO;
import com.example.module.user.dto.UserRoleUpdateRequest;
import com.example.module.user.dto.UserSummaryVO;
import com.example.module.user.service.UserService;
import com.example.security.LoginUser;
import com.example.security.UserContext;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 用户接口（统一前缀 /api/v1，见 docs/技术方案.md 第 7 节）
 *
 * <ul>
 *   <li>GET /api/v1/users/me —— 查看个人资料（UC-S01）
 *   <li>PUT /api/v1/users/me —— 修改真实姓名 / 专业 / 年级
 *   <li>GET /api/v1/users —— 分页查询用户（管理员）
 *   <li>POST /api/v1/users —— 新建用户（管理员）
 *   <li>PUT /api/v1/users/{id} —— 修改用户资料（管理员）
 *   <li>PUT /api/v1/users/{id}/password —— 重置用户密码（管理员）
 *   <li>PUT /api/v1/users/{id}/roles —— 整体替换用户角色（管理员）
 *   <li>DELETE /api/v1/users/{id} —— 删除用户（管理员）
 *   <li>POST /api/v1/users/{id}/restore —— 恢复已删除用户（管理员）
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/users")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;

    /** 当前用户个人资料 */
    @GetMapping("/me")
    public Result<UserProfileVO> me() {
        return Result.ok(userService.getProfile(currentUserId()));
    }

    /** 修改个人资料（专业 / 年级须为字典启用项） */
    @PutMapping("/me")
    public Result<UserProfileVO> updateMe(@Valid @RequestBody UserProfileUpdateRequest request) {
        return Result.ok(userService.updateProfile(currentUserId(), request));
    }

    /** 用户分页（管理员：登录名 / 真实姓名模糊搜索；includeDeleted=true 时含已删除账号） */
    @GetMapping
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).USER_READ)")
    public Result<PageResult<UserSummaryVO>> pageUsers(
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "10") long pageSize,
            @RequestParam(defaultValue = "false") boolean includeDeleted) {
        if (pageNum < 1 || pageSize < 1 || pageSize > 100) {
            throw new BizException(ResultCode.BAD_REQUEST, "分页参数不合法：pageNum≥1，1≤pageSize≤100");
        }
        return Result.ok(userService.pageUsers(keyword, pageNum, pageSize, includeDeleted));
    }

    /** 新建用户（管理员；角色为空默认 STUDENT） */
    @PostMapping
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).USER_MANAGE)")
    public Result<UserSummaryVO> create(@Valid @RequestBody UserCreateRequest request) {
        return Result.ok(userService.createUser(request));
    }

    /** 修改用户资料（管理员） */
    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).USER_MANAGE)")
    public Result<UserSummaryVO> update(
            @PathVariable Long id, @Valid @RequestBody UserAdminUpdateRequest request) {
        return Result.ok(userService.updateUser(id, request));
    }

    /** 重置用户密码（管理员；重置后该用户旧令牌立即失效） */
    @PutMapping("/{id}/password")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).USER_MANAGE)")
    public Result<Void> resetPassword(
            @PathVariable Long id, @Valid @RequestBody AdminPasswordResetRequest request) {
        userService.resetPasswordByAdmin(id, request.getNewPassword(), currentUserId());
        return Result.ok();
    }

    /** 整体替换用户角色（管理员；不能调整自己） */
    @PutMapping("/{id}/roles")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).USER_MANAGE)")
    public Result<Void> updateRoles(
            @PathVariable Long id, @Valid @RequestBody UserRoleUpdateRequest request) {
        userService.updateUserRoles(id, request.getRoles(), currentUserId());
        return Result.ok();
    }

    /** 删除用户（管理员；逻辑删除并清理授权关系，不能删除自己） */
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).USER_MANAGE)")
    public Result<Void> delete(@PathVariable Long id) {
        userService.deleteUser(id, currentUserId());
        return Result.ok();
    }

    /** 恢复已逻辑删除的用户（管理员；角色关系按最小权限恢复为 STUDENT） */
    @PostMapping("/{id}/restore")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).USER_MANAGE)")
    public Result<Void> restore(@PathVariable Long id) {
        userService.restoreUser(id);
        return Result.ok();
    }

    private Long currentUserId() {
        LoginUser current = UserContext.get();
        if (current == null || current.getId() == null) {
            throw new BizException(ResultCode.UNAUTHORIZED, "未登录");
        }
        return current.getId();
    }
}
