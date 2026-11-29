package com.example.module.trial.controller;

import com.example.common.BizException;
import com.example.common.PageResult;
import com.example.common.Result;
import com.example.common.ResultCode;
import com.example.module.trial.dto.ReportVO;
import com.example.module.trial.dto.TrialDetailVO;
import com.example.module.trial.dto.TrialSubmitRequest;
import com.example.module.trial.dto.TrialVO;
import com.example.module.trial.service.TrialService;
import com.example.security.LoginUser;
import com.example.security.UserContext;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 试讲接口（UC-S04 提交试讲 / UC-S05 查看报告，见 docs/技术方案.md §7）
 *
 * <ul>
 *   <li>POST /api/v1/trials —— 提交试讲，同一请求内完成评测并返回报告
 *   <li>GET /api/v1/trials —— 试讲列表（按角色裁剪）
 *   <li>GET /api/v1/trials/{id} —— 试讲详情 + 报告
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/trials")
@RequiredArgsConstructor
public class TrialController {

    private final TrialService trialService;

    @PostMapping
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).TRIAL_SUBMIT)")
    public Result<ReportVO> submit(@Valid @RequestBody TrialSubmitRequest request) {
        return Result.ok(trialService.submit(request, currentUser()));
    }

    @GetMapping
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).TRIAL_READ)")
    public Result<PageResult<TrialVO>> page(
            @RequestParam(required = false) Long taskId,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "10") long pageSize) {
        if (pageNum < 1 || pageSize < 1 || pageSize > 100) {
            throw new BizException(ResultCode.BAD_REQUEST, "分页参数不合法：pageNum≥1，1≤pageSize≤100");
        }
        return Result.ok(trialService.page(taskId, status, pageNum, pageSize, currentUser()));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).TRIAL_READ)")
    public Result<TrialDetailVO> detail(@PathVariable Long id) {
        return Result.ok(trialService.detail(id, currentUser()));
    }

    private LoginUser currentUser() {
        LoginUser current = UserContext.get();
        if (current == null || current.getId() == null) {
            throw new BizException(ResultCode.UNAUTHORIZED, "未登录");
        }
        return current;
    }
}
