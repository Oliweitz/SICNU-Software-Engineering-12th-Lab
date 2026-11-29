package com.example.module.classroom.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/** 虚拟课堂会话实体（classroom_session 表） */
@Data
@TableName("classroom_session")
public class ClassroomSession {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long trialId;

    /** 虚拟学生人数 */
    private Integer studentCount;

    /** 课堂模式（字典 teach_mode） */
    private String mode;

    /** 虚拟学生行为脚本 JSON */
    private String scriptJson;

    private LocalDateTime startedAt;

    private LocalDateTime endedAt;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    @TableLogic private Integer deleted;
}
