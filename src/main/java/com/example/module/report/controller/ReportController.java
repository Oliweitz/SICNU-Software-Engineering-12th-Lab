package com.example.module.report.controller;

import com.example.common.BizException;
import com.example.common.Result;
import com.example.common.ResultCode;
import com.example.module.report.service.ReportService;
import com.example.module.trial.dto.ReportVO;
import com.example.security.LoginUser;
import com.example.security.UserContext;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 评测报告查询接口（UC-S05，只读） */
@RestController
@RequestMapping("/api/v1/reports")
@RequiredArgsConstructor
public class ReportController {

    private final ReportService reportService;

    @GetMapping("/{trialId}")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).REPORT_READ)")
    public Result<ReportVO> getByTrialId(@PathVariable Long trialId) {
        LoginUser current = UserContext.get();
        if (current == null || current.getId() == null) {
            throw new BizException(ResultCode.UNAUTHORIZED, "未登录");
        }
        return Result.ok(reportService.getByTrialId(trialId, current));
    }
}
