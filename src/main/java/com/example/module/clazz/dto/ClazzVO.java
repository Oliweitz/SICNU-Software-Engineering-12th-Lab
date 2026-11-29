package com.example.module.clazz.dto;

import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 班级视图 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ClazzVO {

    private Long id;
    private String name;

    /** 课程字典码（字典 subject） */
    private String course;

    private Long teacherId;
    private String teacherName;
    private Long studentCount;
    private LocalDateTime createdAt;
}
