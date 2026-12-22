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

    /*
     * 代码导读（小组任务可见性判定）：
     * - 学生任务列表：TaskServiceImpl.page 用 and(isNull(groupId).or().in(...)) 控制可见性；
     * - 任务详情：TaskServiceImpl.ensureVisible 调用本方法；
     * - 提交资格：TrialServiceImpl.submit 再查 clazz_group_student，保持同一口径；
     * - 规则：taskGroupId == null → 全班可见；非空 → joinedGroupIds 必须包含它；
     * - 纯函数、无 IO，便于单测覆盖“全班 / 本组 / 未入组”边界。
     */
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
