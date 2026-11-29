package com.example.module.dict.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 字典项视图（前端下拉与标签渲染的统一数据源） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DictItemVO {

    /** 字典码（业务值） */
    private String value;

    /** 中文标签 */
    private String label;

    /** 排序号 */
    private Integer sortNo;
}
