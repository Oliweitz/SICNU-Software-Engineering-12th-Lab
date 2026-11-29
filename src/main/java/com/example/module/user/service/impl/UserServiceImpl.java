package com.example.module.user.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.example.common.BizException;
import com.example.common.ResultCode;
import com.example.common.util.MaskUtil;
import com.example.module.dict.dto.DictItemVO;
import com.example.module.dict.service.DictService;
import com.example.module.user.dto.UserProfileUpdateRequest;
import com.example.module.user.dto.UserProfileVO;
import com.example.module.user.entity.SysUser;
import com.example.module.user.mapper.UserMapper;
import com.example.module.user.service.UserService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/** 用户个人资料实现 */
@Service
@RequiredArgsConstructor
public class UserServiceImpl implements UserService {

    private final UserMapper userMapper;

    private final DictService dictService;

    @Override
    public UserProfileVO getProfile(Long userId) {
        return toVO(findUser(userId));
    }

    @Override
    @Transactional
    public UserProfileVO updateProfile(Long userId, UserProfileUpdateRequest request) {
        SysUser user = findUser(userId);
        String major = normalize(request.getMajor());
        String grade = normalize(request.getGrade());
        validateDictItem("major", major, "专业");
        validateDictItem("grade", grade, "年级");

        userMapper.update(
                null,
                Wrappers.<SysUser>lambdaUpdate()
                        .eq(SysUser::getId, user.getId())
                        .set(SysUser::getRealName, request.getRealName().trim())
                        .set(SysUser::getMajor, major)
                        .set(SysUser::getGrade, grade));
        return toVO(findUser(userId));
    }

    private SysUser findUser(Long userId) {
        SysUser user = userId == null ? null : userMapper.selectById(userId);
        if (user == null) {
            throw new BizException(ResultCode.NOT_FOUND, "用户不存在");
        }
        return user;
    }

    private String normalize(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    private void validateDictItem(String dictType, String value, String label) {
        if (value == null) {
            return;
        }
        List<DictItemVO> items = dictService.listItems(dictType);
        boolean valid = items.stream().anyMatch(item -> item.getValue().equals(value));
        if (!valid) {
            throw new BizException(ResultCode.BAD_REQUEST, label + "取值不合法：" + value);
        }
    }

    private UserProfileVO toVO(SysUser user) {
        return UserProfileVO.builder()
                .id(user.getId())
                .username(user.getUsername())
                .realName(user.getRealName())
                .major(user.getMajor())
                .grade(user.getGrade())
                .phoneMasked(
                        StringUtils.hasText(user.getPhone())
                                ? MaskUtil.maskPhone(user.getPhone())
                                : null)
                .emailMasked(
                        StringUtils.hasText(user.getEmail())
                                ? MaskUtil.maskEmail(user.getEmail())
                                : null)
                .createdAt(user.getCreatedAt())
                .build();
    }
}
