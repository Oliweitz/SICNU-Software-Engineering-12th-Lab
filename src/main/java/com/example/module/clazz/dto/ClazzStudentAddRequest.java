package com.example.module.clazz.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.Data;

/** 批量加入班级成员请求 */
@Data
public class ClazzStudentAddRequest {

    @NotEmpty(message = "请选择要加入班级的学生")
    @Size(max = 100, message = "单次最多添加 100 名学生")
    private List<Long> studentIds;
}
