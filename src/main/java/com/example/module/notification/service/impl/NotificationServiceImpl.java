package com.example.module.notification.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.common.BizException;
import com.example.common.PageResult;
import com.example.common.ResultCode;
import com.example.module.evaluate.DimensionScore;
import com.example.module.notification.dto.NotificationVO;
import com.example.module.notification.entity.UserNotification;
import com.example.module.notification.mapper.UserNotificationMapper;
import com.example.module.notification.service.NotificationService;
import com.example.module.notification.support.WeaknessNotificationFactory;
import com.example.security.LoginUser;
import java.util.List;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

/** 站内通知实现：薄弱项推送 + 已读管理 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationServiceImpl implements NotificationService {

    private static final int UNREAD = 0;

    private static final int READ = 1;

    private final UserNotificationMapper notificationMapper;

    @Override
    public void pushWeakness(Long userId, Long trialId, List<DimensionScore> dimensions) {
        WeaknessNotificationFactory.Draft draft =
                WeaknessNotificationFactory.fromTrial(trialId, dimensions);
        if (draft == null) {
            return;
        }
        UserNotification notification = new UserNotification();
        notification.setUserId(userId);
        notification.setType("WEAKNESS");
        notification.setTitle(draft.title());
        notification.setContent(draft.content());
        notification.setLink(draft.link());
        notification.setBizKey(draft.bizKey());
        notification.setReadFlag(UNREAD);
        try {
            notificationMapper.insert(notification);
        } catch (DuplicateKeyException e) {
            // 同一试讲重复评测：幂等键已存在，静默跳过
            log.debug("薄弱项通知已存在，跳过：bizKey={}", draft.bizKey());
        }
    }

    @Override
    public PageResult<NotificationVO> pageNotifications(
            boolean unreadOnly, long pageNum, long pageSize, LoginUser current) {
        Page<UserNotification> page =
                notificationMapper.selectPage(
                        new Page<>(pageNum, pageSize),
                        Wrappers.<UserNotification>lambdaQuery()
                                .eq(UserNotification::getUserId, current.getId())
                                .eq(unreadOnly, UserNotification::getReadFlag, UNREAD)
                                .orderByDesc(UserNotification::getId));
        List<NotificationVO> records = page.getRecords().stream().map(this::toVo).toList();
        return new PageResult<>(page.getTotal(), records);
    }

    @Override
    public long unreadCount(LoginUser current) {
        return notificationMapper.selectCount(
                Wrappers.<UserNotification>lambdaQuery()
                        .eq(UserNotification::getUserId, current.getId())
                        .eq(UserNotification::getReadFlag, UNREAD));
    }

    @Override
    public void markRead(Long id, LoginUser current) {
        UserNotification notification = id == null ? null : notificationMapper.selectById(id);
        if (notification == null) {
            throw new BizException(ResultCode.NOT_FOUND, "通知不存在");
        }
        if (!Objects.equals(notification.getUserId(), current.getId())) {
            throw new BizException(ResultCode.FORBIDDEN, "无权操作他人的通知");
        }
        if (Objects.equals(notification.getReadFlag(), READ)) {
            return;
        }
        notification.setReadFlag(READ);
        notificationMapper.updateById(notification);
    }

    @Override
    public int markAllRead(LoginUser current) {
        return notificationMapper.update(
                null,
                Wrappers.<UserNotification>lambdaUpdate()
                        .eq(UserNotification::getUserId, current.getId())
                        .eq(UserNotification::getReadFlag, UNREAD)
                        .set(UserNotification::getReadFlag, READ));
    }

    private NotificationVO toVo(UserNotification notification) {
        return NotificationVO.builder()
                .id(notification.getId())
                .type(notification.getType())
                .title(notification.getTitle())
                .content(notification.getContent())
                .link(notification.getLink())
                .readFlag(notification.getReadFlag())
                .createdAt(notification.getCreatedAt())
                .build();
    }
}
