package com.example.module.classroom.controller;

import com.example.common.BizException;
import com.example.common.Result;
import com.example.common.ResultCode;
import com.example.module.classroom.dto.ClassroomCreateRequest;
import com.example.module.classroom.dto.ClassroomEventVO;
import com.example.module.classroom.dto.ClassroomSessionVO;
import com.example.module.classroom.service.ClassroomService;
import com.example.security.LoginUser;
import com.example.security.UserContext;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 虚拟课堂接口（迭代 4）
 *
 * <ul>
 *   <li>POST /api/v1/classrooms —— 为某次试讲创建虚拟课堂会话（生成行为脚本）
 *   <li>GET /api/v1/classrooms/{id} —— 会话详情
 *   <li>GET /api/v1/classrooms/{id}/events —— 已落库的行为事件回放
 *   <li>POST /api/v1/classrooms/{id}/end —— 结束课堂
 *   <li>WebSocket /ws/classroom?sessionId=&token= —— 实时行为事件流
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/classrooms")
@RequiredArgsConstructor
public class ClassroomController {

    private final ClassroomService classroomService;

    @PostMapping
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).TRIAL_READ)")
    public Result<ClassroomSessionVO> create(@Valid @RequestBody ClassroomCreateRequest request) {
        return Result.ok(classroomService.create(request, currentUser()));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).TRIAL_READ)")
    public Result<ClassroomSessionVO> getDetail(@PathVariable Long id) {
        return Result.ok(classroomService.getDetail(id, currentUser()));
    }

    @GetMapping("/{id}/events")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).TRIAL_READ)")
    public Result<List<ClassroomEventVO>> events(@PathVariable Long id) {
        return Result.ok(classroomService.events(id, currentUser()));
    }

    @PostMapping("/{id}/end")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).TRIAL_READ)")
    public Result<ClassroomSessionVO> end(@PathVariable Long id) {
        return Result.ok(classroomService.end(id, currentUser()));
    }

    private LoginUser currentUser() {
        LoginUser current = UserContext.get();
        if (current == null || current.getId() == null) {
            throw new BizException(ResultCode.UNAUTHORIZED, "未登录");
        }
        return current;
    }
}
