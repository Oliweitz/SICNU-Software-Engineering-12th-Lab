package com.example.module.task.controller;

import com.example.common.BizException;
import com.example.common.PageResult;
import com.example.common.Result;
import com.example.common.ResultCode;
import com.example.module.task.dto.TaskQuery;
import com.example.module.task.dto.TaskSaveRequest;
import com.example.module.task.dto.TaskVO;
import com.example.module.task.service.TaskService;
import com.example.security.LoginUser;
import com.example.security.UserContext;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 试讲任务接口（UC-T02 / UC-S03，见 docs/技术方案.md §7）
 *
 * <ul>
 *   <li>GET /api/v1/tasks —— 任务列表（按角色裁剪）
 *   <li>GET /api/v1/tasks/{id} —— 任务详情
 *   <li>POST /api/v1/tasks —— 发布任务（task:manage）
 *   <li>PUT /api/v1/tasks/{id} —— 修改任务（task:manage）
 *   <li>POST /api/v1/tasks/{id}/close —— 关闭任务（task:manage）
 *   <li>DELETE /api/v1/tasks/{id} —— 删除无试讲记录的任务（task:manage）
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/tasks")
@RequiredArgsConstructor
public class TaskController {

    private final TaskService taskService;

    @GetMapping
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).TASK_READ)")
    public Result<PageResult<TaskVO>> pageTasks(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Long clazzId,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "10") long pageSize) {
        validatePage(pageNum, pageSize);
        TaskQuery query = new TaskQuery();
        query.setKeyword(keyword);
        query.setClazzId(clazzId);
        query.setStatus(status);
        query.setPageNum(pageNum);
        query.setPageSize(pageSize);
        return Result.ok(taskService.pageTasks(query, currentUser()));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).TASK_READ)")
    public Result<TaskVO> getDetail(@PathVariable Long id) {
        return Result.ok(taskService.getDetail(id, currentUser()));
    }

    @PostMapping
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).TASK_MANAGE)")
    public Result<Long> create(@Valid @RequestBody TaskSaveRequest request) {
        return Result.ok(taskService.create(request, currentUser()));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).TASK_MANAGE)")
    public Result<Void> update(@PathVariable Long id, @Valid @RequestBody TaskSaveRequest request) {
        taskService.update(id, request, currentUser());
        return Result.ok();
    }

    @PostMapping("/{id}/close")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).TASK_MANAGE)")
    public Result<Void> close(@PathVariable Long id) {
        taskService.close(id, currentUser());
        return Result.ok();
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).TASK_MANAGE)")
    public Result<Void> delete(@PathVariable Long id) {
        taskService.delete(id, currentUser());
        return Result.ok();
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
