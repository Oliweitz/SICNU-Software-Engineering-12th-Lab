package com.example.module.notification.controller;

import com.example.common.BizException;
import com.example.common.PageResult;
import com.example.common.Result;
import com.example.common.ResultCode;
import com.example.module.notification.dto.NotificationVO;
import com.example.module.notification.service.NotificationService;
import com.example.security.LoginUser;
import com.example.security.UserContext;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 站内通知接口（薄弱项主动推送，技术方案 §2.5 9.2）
 *
 * <ul>
 *   <li>GET /api/v1/notifications —— 通知列表（可按未读过滤）
 *   <li>GET /api/v1/notifications/unread-count —— 未读数（顶栏红点）
 *   <li>POST /api/v1/notifications/{id}/read —— 标记单条已读
 *   <li>POST /api/v1/notifications/read-all —— 全部已读
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService notificationService;

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public Result<PageResult<NotificationVO>> pageNotifications(
            @RequestParam(defaultValue = "false") boolean unreadOnly,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "20") long pageSize) {
        if (pageNum < 1 || pageSize < 1 || pageSize > 100) {
            throw new BizException(ResultCode.BAD_REQUEST, "分页参数不合法：pageNum≥1，1≤pageSize≤100");
        }
        return Result.ok(
                notificationService.pageNotifications(
                        unreadOnly, pageNum, pageSize, currentUser()));
    }

    @GetMapping("/unread-count")
    @PreAuthorize("isAuthenticated()")
    public Result<Long> unreadCount() {
        return Result.ok(notificationService.unreadCount(currentUser()));
    }

    @PostMapping("/{id}/read")
    @PreAuthorize("isAuthenticated()")
    public Result<Void> markRead(@PathVariable Long id) {
        notificationService.markRead(id, currentUser());
        return Result.ok(null);
    }

    @PostMapping("/read-all")
    @PreAuthorize("isAuthenticated()")
    public Result<Integer> markAllRead() {
        return Result.ok(notificationService.markAllRead(currentUser()));
    }

    private LoginUser currentUser() {
        LoginUser current = UserContext.get();
        if (current == null || current.getId() == null) {
            throw new BizException(ResultCode.UNAUTHORIZED, "未登录");
        }
        return current;
    }
}
