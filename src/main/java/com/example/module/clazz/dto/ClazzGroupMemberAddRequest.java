package com.example.module.clazz.dto;

import jakarta.validation.constraints.NotEmpty;
import java.util.List;
import lombok.Data;

/** 批量加入小组成员请求 */
@Data
public class ClazzGroupMemberAddRequest {

    @NotEmpty(message = "请至少选择一名学生")
    private List<Long> studentIds;
}
