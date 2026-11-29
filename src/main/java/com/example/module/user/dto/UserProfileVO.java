package com.example.module.user.dto;

import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 个人资料视图（手机号 / 邮箱脱敏后返回） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserProfileVO {

    private Long id;
    private String username;
    private String realName;
    private String major;
    private String grade;
    private String phoneMasked;
    private String emailMasked;
    private LocalDateTime createdAt;
}
