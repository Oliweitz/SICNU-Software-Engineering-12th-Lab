package com.example.module.notification.service;

import com.example.common.PageResult;
import com.example.module.evaluate.DimensionScore;
import com.example.module.notification.dto.NotificationVO;
import com.example.security.LoginUser;
import java.util.List;

/** 站内通知服务（薄弱项主动推送，见技术方案 §2.5 9.2） */
public interface NotificationService {

    /**
     * 试讲评测完成后推送薄弱项提醒（同一试讲幂等，重复评测不重复推送）
     *
     * @param userId 接收学生 id
     * @param trialId 试讲 id
     * @param dimensions 本次报告维度分
     */
    void pushWeakness(Long userId, Long trialId, List<DimensionScore> dimensions);

    /** 当前用户的通知列表（未读数与列表共用同一排序） */
    PageResult<NotificationVO> pageNotifications(
            boolean unreadOnly, long pageNum, long pageSize, LoginUser current);

    /** 当前用户未读数 */
    long unreadCount(LoginUser current);

    /** 标记单条已读（只能操作自己的通知） */
    void markRead(Long id, LoginUser current);

    /** 全部标记已读 */
    int markAllRead(LoginUser current);
}
