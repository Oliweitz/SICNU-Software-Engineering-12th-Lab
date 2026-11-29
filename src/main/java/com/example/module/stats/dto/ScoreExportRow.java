package com.example.module.stats.dto;

import com.alibaba.excel.annotation.ExcelProperty;
import com.alibaba.excel.annotation.write.style.ColumnWidth;
import java.math.BigDecimal;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 班级成绩导出 Excel 行 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ScoreExportRow {

    @ExcelProperty("排名")
    @ColumnWidth(8)
    private Integer rank;

    @ExcelProperty("学号")
    @ColumnWidth(16)
    private String username;

    @ExcelProperty("姓名")
    @ColumnWidth(14)
    private String studentName;

    @ExcelProperty("试讲次数")
    @ColumnWidth(10)
    private Long trialCount;

    @ExcelProperty("平均分")
    @ColumnWidth(10)
    private BigDecimal avgScore;

    @ExcelProperty("最高分")
    @ColumnWidth(10)
    private BigDecimal bestScore;

    @ExcelProperty("最近一次")
    @ColumnWidth(10)
    private BigDecimal latestScore;

    @ExcelProperty("及格率(%)")
    @ColumnWidth(12)
    private BigDecimal passRate;
}
