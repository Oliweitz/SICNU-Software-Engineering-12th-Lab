package com.example.module.log.support;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.YearMonth;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 分区命名与边界计算：保证 pYYYYMM 与上界日期一一对应 */
class SysLogPartitionManagerTest {

    @Test
    @DisplayName("月度分区名与上界（不含）计算正确，跨年连续")
    void buildsMonthlyPartitionNamesAndBounds() {
        assertEquals("p202612", SysLogPartitionManager.partitionName(YearMonth.of(2026, 12)));
        assertEquals("2027-01-01", SysLogPartitionManager.upperBound(YearMonth.of(2026, 12)));

        assertEquals("p202701", SysLogPartitionManager.partitionName(YearMonth.of(2027, 1)));
        assertEquals("2027-02-01", SysLogPartitionManager.upperBound(YearMonth.of(2027, 1)));
    }
}
