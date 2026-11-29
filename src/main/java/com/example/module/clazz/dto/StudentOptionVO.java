package com.example.module.clazz.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 学生候选（教师添加成员时的搜索结果） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StudentOptionVO {

    private Long id;
    private String username;
    private String realName;
    private String major;
    private String grade;
}
