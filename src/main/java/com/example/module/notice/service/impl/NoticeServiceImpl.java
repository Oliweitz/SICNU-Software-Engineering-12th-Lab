package com.example.module.notice.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.common.BizException;
import com.example.common.PageResult;
import com.example.common.ResultCode;
import com.example.module.evaluate.DimensionScore;
import com.example.module.notice.dto.NoticeVO;
import com.example.module.notice.entity.SysNotice;
import com.example.module.notice.mapper.NoticeMapper;
import com.example.module.notice.service.NoticeService;
import com.example.module.notice.support.WeaknessNoticeBuilder;
import com.example.security.LoginUser;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/** 站内通知实现 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NoticeServiceImpl implements NoticeService {

    private static final int READ_FLAG_UNREAD = 0;

    private static final int READ_FLAG_READ = 1;

    private final NoticeMapper noticeMapper;

    @Override
    public void pushWeakness(
            Long userId, Long trialId, String taskTitle, List<DimensionScore> dimensions) {
        if (userId == null) {
            return;
        }
        Optional<WeaknessNoticeBuilder.Draft> draft =
                WeaknessNoticeBuilder.build(dimensions, taskTitle);
        if (draft.isEmpty()) {
            // 六维全部达标：不打扰学生
            return;
        }
        SysNotice notice = new SysNotice();
        notice.setUserId(userId);
        notice.setTitle(draft.get().title());
        notice.setContent(draft.get().content());
        notice.setRefId(trialId);
        notice.setReadFlag(READ_FLAG_UNREAD);
        try {
            noticeMapper.insert(notice);
        } catch (Exception e) {
            // 推送失败不影响试讲提交与报告落库
            log.warn("薄弱项通知推送失败: userId={}, trialId={}", userId, trialId, e);
        }
    }

    @Override
    public PageResult<NoticeVO> page(
            boolean unreadOnly, long pageNum, long pageSize, LoginUser current) {
        Long userId = currentUserId(current);
        LambdaQueryWrapper<SysNotice> wrapper =
                Wrappers.<SysNotice>lambdaQuery()
                        .eq(SysNotice::getUserId, userId)
                        .orderByDesc(SysNotice::getId);
        if (unreadOnly) {
            wrapper.eq(SysNotice::getReadFlag, READ_FLAG_UNREAD);
        }
        Page<SysNotice> page = noticeMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        List<NoticeVO> records = page.getRecords().stream().map(this::toVO).toList();
        return new PageResult<>(page.getTotal(), records);
    }

    @Override
    public long unreadCount(LoginUser current) {
        return noticeMapper.selectCount(
                Wrappers.<SysNotice>lambdaQuery()
                        .eq(SysNotice::getUserId, currentUserId(current))
                        .eq(SysNotice::getReadFlag, READ_FLAG_UNREAD));
    }

    @Override
    public void markRead(Long id, LoginUser current) {
        SysNotice notice = id == null ? null : noticeMapper.selectById(id);
        if (notice == null) {
            throw new BizException(ResultCode.NOT_FOUND, "通知不存在");
        }
        if (!Objects.equals(notice.getUserId(), currentUserId(current))) {
            throw new BizException(ResultCode.FORBIDDEN, "只能操作自己的通知");
        }
        if (Objects.equals(notice.getReadFlag(), READ_FLAG_READ)) {
            return;
        }
        SysNotice update = new SysNotice();
        update.setId(notice.getId());
        update.setReadFlag(READ_FLAG_READ);
        update.setReadAt(LocalDateTime.now());
        noticeMapper.updateById(update);
    }

    @Override
    public int markAllRead(LoginUser current) {
        return noticeMapper.update(
                null,
                Wrappers.<SysNotice>lambdaUpdate()
                        .eq(SysNotice::getUserId, currentUserId(current))
                        .eq(SysNotice::getReadFlag, READ_FLAG_UNREAD)
                        .set(SysNotice::getReadFlag, READ_FLAG_READ)
                        .set(SysNotice::getReadAt, LocalDateTime.now()));
    }

    private NoticeVO toVO(SysNotice notice) {
        return new NoticeVO(
                notice.getId(),
                notice.getTitle(),
                notice.getContent(),
                notice.getRefId(),
                Objects.equals(notice.getReadFlag(), READ_FLAG_READ),
                notice.getCreatedAt());
    }

    private Long currentUserId(LoginUser current) {
        if (current == null || current.getId() == null) {
            throw new BizException(ResultCode.UNAUTHORIZED, "未登录");
        }
        return current.getId();
    }
}
