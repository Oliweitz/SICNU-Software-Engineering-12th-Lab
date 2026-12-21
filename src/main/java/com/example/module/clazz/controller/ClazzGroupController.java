package com.example.module.clazz.controller;

import com.example.common.BizException;
import com.example.common.PageResult;
import com.example.common.Result;
import com.example.common.ResultCode;
import com.example.module.clazz.dto.ClazzGroupMemberAddRequest;
import com.example.module.clazz.dto.ClazzGroupSaveRequest;
import com.example.module.clazz.dto.ClazzGroupVO;
import com.example.module.clazz.dto.ClazzMemberVO;
import com.example.module.clazz.service.ClazzGroupService;
import com.example.security.LoginUser;
import com.example.security.UserContext;
import jakarta.validation.Valid;
import java.util.List;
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
 * 班级小组接口（题目需求 1.3「小组训练」，见 docs/技术方案.md §7）
 *
 * <ul>
 *   <li>GET /api/v1/clazzes/{clazzId}/groups —— 小组列表（含人数）
 *   <li>POST /api/v1/clazzes/{clazzId}/groups —— 新建小组（{@code clazz:manage}）
 *   <li>PUT /api/v1/groups/{groupId} —— 重命名
 *   <li>DELETE /api/v1/groups/{groupId} —— 删除（有任务绑定时拒绝）
 *   <li>GET /api/v1/groups/{groupId}/students —— 成员分页
 *   <li>POST /api/v1/groups/{groupId}/students —— 批量加入本班学生
 *   <li>DELETE /api/v1/groups/{groupId}/students/{studentId} —— 移出成员
 * </ul>
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class ClazzGroupController {

    private final ClazzGroupService clazzGroupService;

    @GetMapping("/clazzes/{clazzId}/groups")
    public Result<List<ClazzGroupVO>> listGroups(@PathVariable Long clazzId) {
        return Result.ok(clazzGroupService.listGroups(clazzId, currentUser()));
    }

    @PostMapping("/clazzes/{clazzId}/groups")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).CLAZZ_MANAGE)")
    public Result<Long> create(
            @PathVariable Long clazzId, @Valid @RequestBody ClazzGroupSaveRequest request) {
        return Result.ok(clazzGroupService.create(clazzId, request, currentUser()));
    }

    @PutMapping("/groups/{groupId}")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).CLAZZ_MANAGE)")
    public Result<Void> rename(
            @PathVariable Long groupId, @Valid @RequestBody ClazzGroupSaveRequest request) {
        clazzGroupService.rename(groupId, request, currentUser());
        return Result.ok();
    }

    @DeleteMapping("/groups/{groupId}")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).CLAZZ_MANAGE)")
    public Result<Void> delete(@PathVariable Long groupId) {
        clazzGroupService.delete(groupId, currentUser());
        return Result.ok();
    }

    @GetMapping("/groups/{groupId}/students")
    public Result<PageResult<ClazzMemberVO>> members(
            @PathVariable Long groupId,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "10") long pageSize) {
        if (pageNum < 1 || pageSize < 1 || pageSize > 100) {
            throw new BizException(ResultCode.BAD_REQUEST, "分页参数不合法：pageNum≥1，1≤pageSize≤100");
        }
        return Result.ok(
                clazzGroupService.pageMembers(groupId, keyword, pageNum, pageSize, currentUser()));
    }

    @PostMapping("/groups/{groupId}/students")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).CLAZZ_MANAGE)")
    public Result<Void> addMembers(
            @PathVariable Long groupId, @Valid @RequestBody ClazzGroupMemberAddRequest request) {
        clazzGroupService.addMembers(groupId, request, currentUser());
        return Result.ok();
    }

    @DeleteMapping("/groups/{groupId}/students/{studentId}")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).CLAZZ_MANAGE)")
    public Result<Void> removeMember(@PathVariable Long groupId, @PathVariable Long studentId) {
        clazzGroupService.removeMember(groupId, studentId, currentUser());
        return Result.ok();
    }

    private LoginUser currentUser() {
        LoginUser current = UserContext.get();
        if (current == null || current.getId() == null) {
            throw new BizException(ResultCode.UNAUTHORIZED, "未登录");
        }
        return current;
    }
}
