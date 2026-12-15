package com.example.module.dict.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 字典项管理视图（含停用项，供后台维护页回显） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DictItemAdminVO {

    /** 主键 */
    private Long id;

    /** 字典码（业务值） */
    private String value;

    /** 中文标签 */
    private String label;

    /** 排序号 */
    private Integer sortNo;

    /** 启用状态：1 启用 / 0 停用 */
    private Integer enabled;
}
