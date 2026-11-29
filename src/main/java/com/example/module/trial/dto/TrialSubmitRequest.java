package com.example.module.trial.dto;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 提交试讲请求（UC-S04） */
@Data
public class TrialSubmitRequest {

    @NotNull(message = "请选择试讲任务")
    private Long taskId;

    /** 试讲稿，含 [导入] / [新授] / [板书] 等标记 */
    @NotBlank(message = "试讲稿不能为空")
    @Size(max = 200000, message = "试讲稿过长")
    private String scriptText;

    /** 实际时长（分钟），可空；为空时用环节时长之和估算语速 */
    @Min(value = 0, message = "实际时长不能为负数")
    private Integer durationActual;

    /** 各环节实测时长（秒）：{"导入":90,"新授":360,"练习":180,"小结":60,"作业":30} */
    private JsonNode stageTimes;

    /** 自评量表：{"volume":4,"posture":3,...}，可为空 */
    private JsonNode selfAssessment;
}
