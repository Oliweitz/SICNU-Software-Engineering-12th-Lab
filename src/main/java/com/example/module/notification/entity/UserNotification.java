package com.example.module.notification.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/** 站内通知（user_notification 表，见 docs/migration/V19__board_sentence_notification.sql） */
@Data
@TableName("user_notification")
public class UserNotification {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 接收人 id（sys_user.id） */
    private Long userId;

    /** 通知类型：WEAKNESS（薄弱项训练提醒） */
    private String type;

    private String title;

    private String content;

    /** 站内跳转地址（如 /stats），可为空 */
    private String link;

    /** 业务幂等键（如 trial:12:weakness），唯一索引防重复推送 */
    private String bizKey;

    /** 已读标记：0 未读 / 1 已读 */
    private Integer readFlag;

    private LocalDateTime createdAt;
}
