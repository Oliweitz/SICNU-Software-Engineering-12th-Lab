package com.example.module.stats.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 维度平均分 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DimensionAvgVO {

    private String key;
    private String name;
    private Double avgScore;
}
