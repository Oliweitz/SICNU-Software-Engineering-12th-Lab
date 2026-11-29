package com.example.module.dict.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/** 数据字典类型实体（sys_dict_type 表，见 docs/init.sql 第 5.2 节） */
@Data
@TableName("sys_dict_type")
public class SysDictType {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 字典类型编码（全局唯一，小写下划线） */
    private String dictType;

    /** 字典名称 */
    private String dictName;

    /** 用途说明 */
    private String remark;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    @TableLogic private Integer deleted;
}
