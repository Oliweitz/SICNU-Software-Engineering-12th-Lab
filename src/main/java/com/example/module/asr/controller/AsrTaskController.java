package com.example.module.asr.controller;

import com.example.common.BizException;
import com.example.common.Result;
import com.example.common.ResultCode;
import com.example.module.asr.dto.AsrTaskVO;
import com.example.module.asr.service.AsrTaskService;
import com.example.security.LoginUser;
import com.example.security.UserContext;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 试讲 ASR 异步任务接口；创建后立即返回，前端轮询状态。 */
@RestController
@RequestMapping("/api/v1/trials")
@RequiredArgsConstructor
public class AsrTaskController {

    private final AsrTaskService asrTaskService;

    @PostMapping("/{id}/asr-task")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).TRIAL_SUBMIT)")
    public Result<AsrTaskVO> start(@PathVariable Long id) {
        return Result.ok(asrTaskService.start(id, currentUser()));
    }

    @GetMapping("/{id}/asr-task")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).TRIAL_READ)")
    public Result<AsrTaskVO> get(@PathVariable Long id) {
        return Result.ok(asrTaskService.get(id, currentUser()));
    }

    private static LoginUser currentUser() {
        LoginUser current = UserContext.get();
        if (current == null || current.getId() == null) {
            throw new BizException(ResultCode.UNAUTHORIZED, "未登录");
        }
        return current;
    }
}
