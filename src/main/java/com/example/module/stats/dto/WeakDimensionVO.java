package com.example.module.stats.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 薄弱维度（技术方案 §2.5 9.2：薄弱项不主动推送，以列表形式呈现） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WeakDimensionVO {

    /** 维度标识（{@code Dimension#getKey()}） */
    private String key;

    /** 维度中文名 */
    private String name;

    /** 维度均分 */
    private Double avgScore;

    /** 面向学生的建议话术 */
    private String reason;
}
