package com.example.module.notice.service;

import com.example.common.PageResult;
import com.example.module.evaluate.DimensionScore;
import com.example.module.notice.dto.NoticeVO;
import com.example.security.LoginUser;
import java.util.List;

/** 站内通知服务（技术方案 §2.5 9.2 薄弱项主动推送） */
public interface NoticeService {

    /**
     * 推送薄弱项通知
     *
     * <p>报告生成后调用：只有存在低于待提高线的维度时才写通知，全部达标则静默跳过。 推送失败只记 WARN，不影响试讲提交与报告落库（与证书颁发的容错口径一致）。
     *
     * @param userId 接收人（试讲学生）
     * @param trialId 关联试讲 id
     * @param taskTitle 任务标题（用于通知标题）
     * @param dimensions 本次报告的维度得分
     */
    void pushWeakness(Long userId, Long trialId, String taskTitle, List<DimensionScore> dimensions);

    /**
     * 我的通知分页
     *
     * @param unreadOnly 只看未读
     * @param pageNum 页码（≥1）
     * @param pageSize 每页条数（1~100）
     * @param current 当前登录用户（只能查自己的通知）
     */
    PageResult<NoticeVO> page(boolean unreadOnly, long pageNum, long pageSize, LoginUser current);

    /** 我的未读通知数（顶栏角标） */
    long unreadCount(LoginUser current);

    /** 标记单条已读；非本人通知返回 403 */
    void markRead(Long id, LoginUser current);

    /**
     * 全部标记已读
     *
     * @return 本次更新条数
     */
    int markAllRead(LoginUser current);
}
