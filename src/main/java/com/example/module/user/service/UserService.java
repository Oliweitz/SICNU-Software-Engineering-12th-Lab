package com.example.module.user.service;

import com.example.module.user.dto.UserProfileUpdateRequest;
import com.example.module.user.dto.UserProfileVO;

/** 用户个人资料服务 */
public interface UserService {

    /** 查询个人资料（手机号 / 邮箱脱敏） */
    UserProfileVO getProfile(Long userId);

    /** 修改真实姓名、专业、年级（专业 / 年级须为字典启用项） */
    UserProfileVO updateProfile(Long userId, UserProfileUpdateRequest request);
}
