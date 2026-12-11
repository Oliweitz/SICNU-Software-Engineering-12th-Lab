package com.example.module.task.support;

import java.util.Set;

/**
 * 任务可见范围判定（题目需求 1.3「小组训练」）
 *
 * <p>规则非常小但影响面大（学生能看到哪些任务），单独抽成纯函数便于单测：
 *
 * <ul>
 *   <li>{@code groupId == null}：全班任务，班级内的学生都可见
 *   <li>{@code groupId != null}：只有该小组的学生可见
 * </ul>
 *
 * <p>教师/管理员不受此限制（他们看任务是为了管理与批阅），本类只回答「学生视角」。
 */
public final class TaskAudience {

    private TaskAudience() {}

    /**
     * 学生是否能看到该任务
     *
     * @param taskGroupId 任务限定的小组 id（null 表示全班）
     * @param joinedGroupIds 学生已加入的小组 id 集合（可为 null）
     * @return true 表示可见
     */
    public static boolean visibleToStudent(Long taskGroupId, Set<Long> joinedGroupIds) {
        if (taskGroupId == null) {
            return true;
        }
        return joinedGroupIds != null && joinedGroupIds.contains(taskGroupId);
    }
}
