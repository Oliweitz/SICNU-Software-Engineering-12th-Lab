package com.example.module.clazz.dto;

import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 班级成员视图 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ClazzMemberVO {

    private Long studentId;
    private String username;
    private String realName;
    private String major;
    private String grade;
    private LocalDateTime joinedAt;
}
