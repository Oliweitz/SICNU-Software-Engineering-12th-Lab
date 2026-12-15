package com.example.module.notice.dto;

import java.time.LocalDateTime;

/**
 * 站内通知视图
 *
 * @param id 通知 id
 * @param title 标题
 * @param content 正文（薄弱维度与训练建议）
 * @param refId 关联试讲 id（前端据此跳转 {@code /reports/:trialId}）
 * @param read 是否已读
 * @param createdAt 创建时间
 */
public record NoticeVO(
        Long id, String title, String content, Long refId, boolean read, LocalDateTime createdAt) {}
