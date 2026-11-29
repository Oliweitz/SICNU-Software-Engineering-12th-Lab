package com.example.module.resource.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/** 教学资源实体（resource 表：教案 / 板书模板 / 试讲范例 / 评分细则） */
@Data
@TableName("resource")
public class Resource {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 资源类型（字典 resource_type） */
    private String type;

    /** 学科（字典 subject，通用模板填 GENERAL） */
    private String subject;

    private String title;

    /** 文本内容（RUBRIC 类型为评分细则 JSON） */
    private String content;

    private String filePath;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    @TableLogic private Integer deleted;
}
