package com.example.module.report.service;

import com.example.module.trial.dto.ReportVO;
import com.example.security.LoginUser;

/**
 * 评测报告查询服务（只读，不参与评测计算）
 *
 * <p>报告由 trial 模块在提交试讲时生成；本模块只负责权限校验与 VO 组装。
 */
public interface ReportService {

    /** 按试讲 id 查询报告 */
    ReportVO getByTrialId(Long trialId, LoginUser current);
}
