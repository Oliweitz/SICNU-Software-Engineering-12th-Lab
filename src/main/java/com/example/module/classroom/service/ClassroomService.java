package com.example.module.classroom.service;

import com.example.module.classroom.dto.ClassroomCreateRequest;
import com.example.module.classroom.dto.ClassroomEventVO;
import com.example.module.classroom.dto.ClassroomSessionVO;
import com.example.module.classroom.entity.ClassroomSession;
import com.example.security.LoginUser;
import java.util.List;

/**
 * 虚拟课堂服务（UC-S04 辅助 / 迭代 4）
 *
 * <p>会话创建时生成虚拟学生行为脚本并落库；WebSocket 按脚本回放事件，每条事件写入 {@code student_behavior_event}，供教师复盘与后续统计。
 */
public interface ClassroomService {

    ClassroomSessionVO create(ClassroomCreateRequest request, LoginUser current);

    ClassroomSessionVO getDetail(Long id, LoginUser current);

    List<ClassroomEventVO> events(Long id, LoginUser current);

    /** 主动结束课堂（把 ended_at 置为当前时间） */
    ClassroomSessionVO end(Long id, LoginUser current);

    /** WebSocket 握手时校验访问权并返回会话实体 */
    ClassroomSession sessionForWebSocket(Long id, LoginUser current);

    /** WebSocket 回放时持久化一条行为事件，返回带 id 与统一时间戳的事件视图（非活跃会话返回 null） */
    ClassroomEventVO recordEvent(
            Long sessionId, int studentNo, String behavior, String payloadJson);

    /** 会话是否仍在进行中（ended_at 为空） */
    boolean isActive(Long sessionId);

    /** 脚本回放完成时结束会话（幂等） */
    void finish(Long sessionId);
}
