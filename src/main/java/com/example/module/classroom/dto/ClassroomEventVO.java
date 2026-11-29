package com.example.module.classroom.dto;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 虚拟学生行为事件视图 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ClassroomEventVO {

    private Long id;
    private Long sessionId;
    private Integer studentNo;
    private String behavior;
    private LocalDateTime occurredAt;
    private JsonNode payload;
}
