package com.example.module.user.dto;

import java.time.LocalDateTime;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 用户列表视图（管理员用户管理页；手机号 / 邮箱脱敏后返回） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserSummaryVO {

    private Long id;
    private String username;
    private String realName;
    private String major;
    private String grade;
    private String phoneMasked;
    private String emailMasked;

    /** 角色码列表（STUDENT / TEACHER / ADMIN） */
    private List<String> roles;

    /** 是否已逻辑删除（仅 includeDeleted=true 的列表可能出现 true） */
    private Boolean deleted;

    private LocalDateTime createdAt;
}
