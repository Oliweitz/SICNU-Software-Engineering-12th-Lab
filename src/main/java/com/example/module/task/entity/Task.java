package com.example.module.task.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/** 试讲任务实体（task 表，见 docs/init.sql 第 5.3 节） */
@Data
@TableName("task")
public class Task {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 任务标题 */
    private String title;

    /** 发布到的班级 */
    private Long clazzId;

    /**
     * 限定小组（{@code clazz_group.id}，NULL 表示发给全班）
     *
     * <p>对应题目需求 1.3「小组训练」：任务只对本组学生可见、可领取。
     */
    private Long groupId;

    /** 学科（字典 subject） */
    private String subject;

    /** 学段（字典 stage） */
    private String stage;

    /** 教材版本（字典 textbook_version，可空） */
    private String textbookVersion;

    /** 训练模式（字典 teach_mode） */
    private String mode;

    /** 规定时长（分钟） */
    private Integer durationMinutes;

    /** 截止时间 */
    private LocalDateTime deadline;

    /** 评分标准 JSON（维度权重 + 知识点清单） */
    private String rubricJson;

    /** 状态（字典 task_status：DRAFT / PUBLISHED / CLOSED） */
    private String status;

    /** 发布教师 id */
    private Long createdBy;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    @TableLogic private Integer deleted;
}
