package com.example.module.review.controller;

import com.example.common.BizException;
import com.example.common.PageResult;
import com.example.common.Result;
import com.example.common.ResultCode;
import com.example.module.review.dto.ReviewCreateRequest;
import com.example.module.review.dto.ReviewQuery;
import com.example.module.review.dto.ReviewVO;
import com.example.module.review.service.ReviewService;
import com.example.security.LoginUser;
import com.example.security.UserContext;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 教师批阅接口（UC-T03，见 docs/技术方案.md §7）
 *
 * <ul>
 *   <li>POST /api/v1/reviews —— 教师 / 管理员提交评分与文字点评（review:manage）
 *   <li>GET /api/v1/reviews —— 批阅列表（学生看自己的、教师看自己任务/班级、管理员全部）
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/reviews")
@RequiredArgsConstructor
public class ReviewController {

    private final ReviewService reviewService;

    @PostMapping
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).REVIEW_MANAGE)")
    public Result<ReviewVO> create(@Valid @RequestBody ReviewCreateRequest request) {
        return Result.ok(reviewService.create(request, currentUser()));
    }

    @GetMapping
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).TRIAL_READ)")
    public Result<PageResult<ReviewVO>> page(ReviewQuery query) {
        if (query.getPageNum() < 1 || query.getPageSize() < 1 || query.getPageSize() > 100) {
            throw new BizException(ResultCode.BAD_REQUEST, "分页参数不合法：pageNum≥1，1≤pageSize≤100");
        }
        return Result.ok(reviewService.page(query, currentUser()));
    }

    private LoginUser currentUser() {
        LoginUser current = UserContext.get();
        if (current == null || current.getId() == null) {
            throw new BizException(ResultCode.UNAUTHORIZED, "未登录");
        }
        return current;
    }
}
