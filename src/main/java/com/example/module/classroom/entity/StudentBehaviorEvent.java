package com.example.module.classroom.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/** 虚拟学生行为事件实体（student_behavior_event 表，仅追加） */
@Data
@TableName("student_behavior_event")
public class StudentBehaviorEvent {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long sessionId;

    private Integer studentNo;

    /** 行为（字典 student_behavior） */
    private String behavior;

    private LocalDateTime occurredAt;

    private String payloadJson;

    private LocalDateTime createdAt;
}
