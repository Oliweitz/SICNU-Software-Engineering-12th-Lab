package com.example.module.dict.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 字典类型视图 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DictTypeVO {

    private String dictType;
    private String dictName;
    private String remark;
}
