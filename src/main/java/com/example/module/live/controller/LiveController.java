package com.example.module.live.controller;

import com.example.common.BizException;
import com.example.common.Result;
import com.example.common.ResultCode;
import com.example.module.live.dto.LiveStreamVO;
import com.example.module.live.service.LiveStreamService;
import com.example.security.LoginUser;
import com.example.security.UserContext;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 直播观摩接口（题目需求 3.3，见 docs/技术方案.md §7 与 docs/直播接入方案.md）
 *
 * <ul>
 *   <li>GET /api/v1/trials/{id}/live —— 返回 HLS 观看地址（教师/管理员）与学生推流地址（本人）
 * </ul>
 *
 * <p>未部署 SRS 时返回 {@code available=false}，前端自动降级为「文字观摩点评」，不影响主流程。
 */
@RestController
@RequestMapping("/api/v1/trials")
@RequiredArgsConstructor
public class LiveController {

    private final LiveStreamService liveStreamService;

    @GetMapping("/{id}/live")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).TRIAL_READ)")
    public Result<LiveStreamVO> live(@PathVariable Long id) {
        return Result.ok(liveStreamService.stream(id, currentUser()));
    }

    private LoginUser currentUser() {
        LoginUser current = UserContext.get();
        if (current == null || current.getId() == null) {
            throw new BizException(ResultCode.UNAUTHORIZED, "未登录");
        }
        return current;
    }
}
