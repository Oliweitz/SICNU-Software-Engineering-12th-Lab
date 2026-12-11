package com.example.module.clazz.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 班级小组视图 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ClazzGroupVO {

    private Long id;

    private Long clazzId;

    /** 小组名称 */
    private String name;

    /** 小组成员数 */
    private Long memberCount;
}
