package com.example.module.demo.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Flink 实时告警输出（如某学生连续走神） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RealtimeAlert {

    private Long sessionId;

    private Integer studentNo;

    private String type;

    private Integer count;

    private String time;
}
