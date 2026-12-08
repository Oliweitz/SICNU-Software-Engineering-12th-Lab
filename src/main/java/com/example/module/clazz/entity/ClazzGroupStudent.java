package com.example.module.clazz.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 小组-学生关系实体（{@code clazz_group_student} 表）
 *
 * <p>纯关系表：豁免 {@code updated_at} / {@code deleted}（见 docs/数据库设计规范.md 第 3 节白名单）， 移出小组即物理删除该行。
 */
@Data
@TableName("clazz_group_student")
public class ClazzGroupStudent {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 小组 id（clazz_group.id） */
    private Long groupId;

    /** 学生 id（sys_user.id） */
    private Long studentId;

    /** 加入小组时间 */
    private LocalDateTime createdAt;
}
