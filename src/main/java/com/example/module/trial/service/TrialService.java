package com.example.module.trial.service;

import com.example.common.PageResult;
import com.example.module.trial.dto.ReportVO;
import com.example.module.trial.dto.TrialDetailVO;
import com.example.module.trial.dto.TrialSubmitRequest;
import com.example.module.trial.dto.TrialVO;
import com.example.security.LoginUser;

/**
 * 试讲提交与查询服务（UC-S04 / UC-S05）
 *
 * <p>提交试讲时在**同一事务内**完成「试讲落库 → 规则评测 → 报告落库 → 状态更新」， 评测未产出任何维度分时回滚，避免把「未评测」写成 0 分。
 */
public interface TrialService {

    /** 学生提交试讲并返回评测报告 */
    ReportVO submit(TrialSubmitRequest request, LoginUser current);

    /** 试讲列表（学生看自己；教师看自己任务 / 班级；管理员全部） */
    PageResult<TrialVO> page(
            Long taskId, String status, long pageNum, long pageSize, LoginUser current);

    /** 试讲详情 + 报告 */
    TrialDetailVO detail(Long id, LoginUser current);
}
