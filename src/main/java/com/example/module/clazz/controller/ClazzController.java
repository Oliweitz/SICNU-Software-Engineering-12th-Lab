package com.example.module.clazz.controller;

import com.example.common.BizException;
import com.example.common.PageResult;
import com.example.common.Result;
import com.example.common.ResultCode;
import com.example.module.clazz.dto.ClazzMemberVO;
import com.example.module.clazz.dto.ClazzSaveRequest;
import com.example.module.clazz.dto.ClazzStudentAddRequest;
import com.example.module.clazz.dto.ClazzVO;
import com.example.module.clazz.dto.StudentOptionVO;
import com.example.module.clazz.service.ClazzService;
import com.example.security.LoginUser;
import com.example.security.UserContext;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 班级管理接口（UC-T01 管理班级 / UC-S02 加入班级，见 docs/技术方案.md §7）
 *
 * <p>查询接口按当前用户身份裁剪可见范围（管理员全部 / 教师自己的班 / 学生已加入的班）， 写接口统一要求 {@code clazz:manage} 权限，并由 Service
 * 再次校验班级归属。
 */
@RestController
@RequestMapping("/api/v1/clazzes")
@RequiredArgsConstructor
public class ClazzController {

    private final ClazzService clazzService;

    /** 班级列表 */
    @GetMapping
    public Result<PageResult<ClazzVO>> page(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String course,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "10") long pageSize) {
        validatePage(pageNum, pageSize);
        return Result.ok(clazzService.page(keyword, course, pageNum, pageSize, currentUser()));
    }

    /** 班级详情 */
    @GetMapping("/{id}")
    public Result<ClazzVO> detail(@PathVariable Long id) {
        return Result.ok(clazzService.detail(id, currentUser()));
    }

    /** 新建班级 */
    @PostMapping
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).CLAZZ_MANAGE)")
    public Result<Long> create(@Valid @RequestBody ClazzSaveRequest request) {
        return Result.ok(clazzService.create(request, currentUser()));
    }

    /** 修改班级 */
    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).CLAZZ_MANAGE)")
    public Result<Void> update(
            @PathVariable Long id, @Valid @RequestBody ClazzSaveRequest request) {
        clazzService.update(id, request, currentUser());
        return Result.ok();
    }

    /** 删除班级（逻辑删除，同时解除成员关系） */
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).CLAZZ_MANAGE)")
    public Result<Void> delete(@PathVariable Long id) {
        clazzService.delete(id, currentUser());
        return Result.ok();
    }

    /** 班级成员分页 */
    @GetMapping("/{id}/students")
    public Result<PageResult<ClazzMemberVO>> students(
            @PathVariable Long id,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "10") long pageSize) {
        validatePage(pageNum, pageSize);
        return Result.ok(clazzService.pageStudents(id, keyword, pageNum, pageSize, currentUser()));
    }

    /** 批量添加班级成员 */
    @PostMapping("/{id}/students")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).CLAZZ_MANAGE)")
    public Result<Void> addStudents(
            @PathVariable Long id, @Valid @RequestBody ClazzStudentAddRequest request) {
        clazzService.addStudents(id, request, currentUser());
        return Result.ok();
    }

    /** 移出班级成员 */
    @DeleteMapping("/{id}/students/{studentId}")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).CLAZZ_MANAGE)")
    public Result<Void> removeStudent(@PathVariable Long id, @PathVariable Long studentId) {
        clazzService.removeStudent(id, studentId, currentUser());
        return Result.ok();
    }

    /** 学生候选（教师添加成员时搜索，最多 20 条） */
    @GetMapping("/student-candidates")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).CLAZZ_MANAGE)")
    public Result<List<StudentOptionVO>> studentCandidates(
            @RequestParam(required = false) String keyword) {
        return Result.ok(clazzService.searchStudents(keyword));
    }

    private LoginUser currentUser() {
        LoginUser current = UserContext.get();
        if (current == null || current.getId() == null) {
            throw new BizException(ResultCode.UNAUTHORIZED, "未登录");
        }
        return current;
    }

    private void validatePage(long pageNum, long pageSize) {
        if (pageNum < 1 || pageSize < 1 || pageSize > 100) {
            throw new BizException(ResultCode.BAD_REQUEST, "分页参数不合法：pageNum≥1，1≤pageSize≤100");
        }
    }
}
