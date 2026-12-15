package com.example.module.notice.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 站内通知实体（sys_notice 表）
 *
 * <p>对应题目需求 9.2：评测报告生成后，把薄弱维度与训练建议主动推送给学生本人。
 */
@Data
@TableName("sys_notice")
public class SysNotice {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 接收人 id（sys_user.id） */
    private Long userId;

    /** 通知标题 */
    private String title;

    /** 通知正文 */
    private String content;

    /** 关联业务 id（试讲 id，前端据此跳转评测报告） */
    private Long refId;

    /** 已读标记：0 未读 / 1 已读 */
    private Integer readFlag;

    /** 阅读时间（NULL 表示未读） */
    private LocalDateTime readAt;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    @TableLogic private Integer deleted;
}
