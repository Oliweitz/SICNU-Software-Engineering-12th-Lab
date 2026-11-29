package com.example.module.classroom.dto;

import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 会话脚本中的一条预设行为事件 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ClassroomScriptEvent {

    private Integer studentNo;
    private String behavior;

    /** 距上一条事件的间隔（毫秒） */
    private Integer delayMs;

    private Map<String, Object> payload;
}
