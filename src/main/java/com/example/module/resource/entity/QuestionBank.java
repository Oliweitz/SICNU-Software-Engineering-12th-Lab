package com.example.module.resource.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/** 题库实体（question_bank 表：试讲题 / 结构化面试题 / 教资真题） */
@Data
@TableName("question_bank")
public class QuestionBank {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 学科（字典 subject） */
    private String subject;

    /** 学段（字典 stage） */
    private String stage;

    /** 题目类型（字典 question_type） */
    private String type;

    private String content;

    private String answerHint;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    @TableLogic private Integer deleted;
}
