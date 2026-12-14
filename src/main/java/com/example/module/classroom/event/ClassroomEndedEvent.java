package com.example.module.classroom.event;

/** 虚拟课堂结束事件：由服务层发布，WebSocket 处理器监听后关闭房间连接并取消未执行的脚本任务 */
public record ClassroomEndedEvent(Long sessionId) {}
