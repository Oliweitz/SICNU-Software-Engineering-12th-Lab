package com.example.module.clazz.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 班级小组实体（{@code clazz_group} 表，迭代 5）
 *
 * <p>对应题目需求 1.3「小组训练」：小组是**班级内部的子集**，任务可以只发给某个小组 （{@code task.group_id} 为空表示发给全班）。小组不跨班，也不单独维护学生类型。
 */
@Data
@TableName("clazz_group")
public class ClazzGroup {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 所属班级（clazz.id） */
    private Long clazzId;

    /** 小组名称（同班内不重名，由 Service 校验） */
    private String name;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    @TableLogic private Integer deleted;
}
