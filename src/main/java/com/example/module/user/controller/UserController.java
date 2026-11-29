package com.example.module.user.controller;

import com.example.common.BizException;
import com.example.common.Result;
import com.example.common.ResultCode;
import com.example.module.user.dto.UserProfileUpdateRequest;
import com.example.module.user.dto.UserProfileVO;
import com.example.module.user.service.UserService;
import com.example.security.LoginUser;
import com.example.security.UserContext;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 用户接口（统一前缀 /api/v1，见 docs/技术方案.md 第 7 节）
 *
 * <ul>
 *   <li>GET /api/v1/users/me —— 查看个人资料（UC-S01）
 *   <li>PUT /api/v1/users/me —— 修改真实姓名 / 专业 / 年级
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

    private Long currentUserId() {
        LoginUser current = UserContext.get();
        if (current == null || current.getId() == null) {
            throw new BizException(ResultCode.UNAUTHORIZED, "未登录");
        }
        return current.getId();
    }
}
