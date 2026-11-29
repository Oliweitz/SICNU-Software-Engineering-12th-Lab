package com.example.module.classroom.dto;

import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 虚拟课堂会话视图 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ClassroomSessionVO {

    private Long id;
    private Long trialId;
    private Long taskId;
    private String taskTitle;
    private Long studentId;
    private String studentName;
    private Integer studentCount;
    private String mode;

    /** RUNNING / ENDED */
    private String status;

    private LocalDateTime startedAt;
    private LocalDateTime endedAt;
    private Long eventCount;
}
