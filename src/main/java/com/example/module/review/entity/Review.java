package com.example.module.review.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;

/** 教师批阅实体（review 表，试讲 1—N 批阅） */
@Data
@TableName("review")
public class Review {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long trialId;

    private Long teacherId;

    /** 教师评分（0.0~100.0） */
    private BigDecimal score;

    /** 文字点评 */
    private String comment;

    /**
     * 语音点评音频的相对路径（迭代 5，可空）
     *
     * <p>对应题目需求 8.3「文字 / 语音点评」：教师可录一段语音点评，与文字点评并存； NULL 表示只做了文字点评。
     */
    private String audioPath;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    @TableLogic private Integer deleted;
}
