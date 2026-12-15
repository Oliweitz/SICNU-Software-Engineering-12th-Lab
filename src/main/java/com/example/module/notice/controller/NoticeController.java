package com.example.module.notice.controller;

import com.example.common.BizException;
import com.example.common.PageResult;
import com.example.common.Result;
import com.example.common.ResultCode;
import com.example.module.notice.dto.NoticeVO;
import com.example.module.notice.service.NoticeService;
import com.example.security.LoginUser;
import com.example.security.UserContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 站内通知接口（技术方案 §2.5 9.2）
 *
 * <ul>
 *   <li>GET /api/v1/notices —— 我的通知分页（{@code unreadOnly=true} 只看未读）
 *   <li>GET /api/v1/notices/unread-count —— 我的未读通知数（顶栏角标）
 *   <li>POST /api/v1/notices/{id}/read —— 单条标记已读
 *   <li>POST /api/v1/notices/read-all —— 全部标记已读
 * </ul>
 *
 * <p>通知只面向接收人本人，接口只要求登录，不看权限点——数据范围在 Service 层按 user_id 收敛。
 */
@RestController
@RequestMapping("/api/v1/notices")
@RequiredArgsConstructor
public class NoticeController {

    private final NoticeService noticeService;

    @GetMapping
    public Result<PageResult<NoticeVO>> page(
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "20") long pageSize,
            @RequestParam(defaultValue = "false") boolean unreadOnly) {
        if (pageNum < 1 || pageSize < 1 || pageSize > 100) {
            throw new BizException(ResultCode.BAD_REQUEST, "分页参数不合法：pageNum≥1，1≤pageSize≤100");
        }
        return Result.ok(noticeService.page(unreadOnly, pageNum, pageSize, currentUser()));
    }

    @GetMapping("/unread-count")
    public Result<Long> unreadCount() {
        return Result.ok(noticeService.unreadCount(currentUser()));
    }

    @PostMapping("/{id}/read")
    public Result<Void> markRead(@PathVariable Long id) {
        noticeService.markRead(id, currentUser());
        return Result.ok();
    }

    @PostMapping("/read-all")
    public Result<Integer> markAllRead() {
        return Result.ok(noticeService.markAllRead(currentUser()));
    }

    private LoginUser currentUser() {
        LoginUser current = UserContext.get();
        if (current == null || current.getId() == null) {
            throw new BizException(ResultCode.UNAUTHORIZED, "未登录");
        }
        return current;
    }
}
