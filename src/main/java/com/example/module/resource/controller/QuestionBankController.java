package com.example.module.resource.controller;

import com.example.common.BizException;
import com.example.common.PageResult;
import com.example.common.Result;
import com.example.common.ResultCode;
import com.example.module.resource.dto.QuestionBankQuery;
import com.example.module.resource.dto.QuestionBankSaveRequest;
import com.example.module.resource.dto.QuestionBankVO;
import com.example.module.resource.service.ResourceService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 题库接口（UC-S06 / UC-A02）
 *
 * <p>查询：任何已登录用户；维护（resource:manage）：管理员。 题目类型含 TRIAL / STRUCTURED / REAL 三种。
 */
@RestController
@RequestMapping("/api/v1/question-bank")
@RequiredArgsConstructor
public class QuestionBankController {

    private final ResourceService resourceService;

    @GetMapping
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).RESOURCE_READ)")
    public Result<PageResult<QuestionBankVO>> pageQuestions(QuestionBankQuery query) {
        validatePage(query.getPageNum(), query.getPageSize());
        return Result.ok(resourceService.pageQuestions(query));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).RESOURCE_READ)")
    public Result<QuestionBankVO> getQuestion(@PathVariable Long id) {
        return Result.ok(resourceService.getQuestion(id));
    }

    @PostMapping
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).RESOURCE_MANAGE)")
    public Result<Long> create(@Valid @RequestBody QuestionBankSaveRequest request) {
        return Result.ok(resourceService.createQuestion(request));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).RESOURCE_MANAGE)")
    public Result<Void> update(
            @PathVariable Long id, @Valid @RequestBody QuestionBankSaveRequest request) {
        resourceService.updateQuestion(id, request);
        return Result.ok();
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).RESOURCE_MANAGE)")
    public Result<Void> delete(@PathVariable Long id) {
        resourceService.deleteQuestion(id);
        return Result.ok();
    }

    private void validatePage(long pageNum, long pageSize) {
        if (pageNum < 1 || pageSize < 1 || pageSize > 100) {
            throw new BizException(ResultCode.BAD_REQUEST, "分页参数不合法：pageNum≥1，1≤pageSize≤100");
        }
    }
}
