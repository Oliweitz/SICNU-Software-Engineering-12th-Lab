package com.example.module.dict.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/** 数据字典项实体（sys_dict_item 表，见 docs/init.sql 第 5.2 节） */
@Data
@TableName("sys_dict_item")
public class SysDictItem {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 所属字典类型 */
    private String dictType;

    /** 字典码（业务表实际存储值） */
    private String itemValue;

    /** 中文标签 */
    private String itemLabel;

    /** 排序号 */
    private Integer sortNo;

    /** 启用状态：1 启用 / 0 停用 */
    private Integer enabled;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    @TableLogic private Integer deleted;
}
