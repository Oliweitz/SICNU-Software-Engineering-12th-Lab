package com.example.module.task.support;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 小组任务可见性（题目需求 1.3「小组训练」） */
class TaskAudienceTest {

    @Test
    @DisplayName("全班任务（groupId 为空）：班内学生都可见")
    void classWideTaskVisibleToAll() {
        assertTrue(TaskAudience.visibleToStudent(null, Set.of()));
        assertTrue(TaskAudience.visibleToStudent(null, Set.of(1L, 2L)));
        assertTrue(TaskAudience.visibleToStudent(null, null));
    }

    @Test
    @DisplayName("小组任务：只有该组学生可见")
    void groupTaskOnlyVisibleToMembers() {
        assertTrue(TaskAudience.visibleToStudent(7L, Set.of(7L, 8L)));
        assertFalse(TaskAudience.visibleToStudent(7L, Set.of(8L)));
        assertFalse(TaskAudience.visibleToStudent(7L, Set.of()));
        assertFalse(TaskAudience.visibleToStudent(7L, null));
    }
}
