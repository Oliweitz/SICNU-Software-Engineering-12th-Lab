package com.example.module.log.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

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

    @Test
    @DisplayName("DDL 标识符白名单：仅接受 p_history / p_max / pYYYYMM，注入串与空值被拒绝")
    void rejectsUnsafePartitionNames() {
        assertEquals("p202612", SysLogPartitionManager.requireSafePartition("p202612"));
        assertEquals("p_max", SysLogPartitionManager.requireSafePartition("p_max"));
        assertThrows(
                IllegalArgumentException.class,
                () -> SysLogPartitionManager.requireSafePartition("p202612; DROP TABLE sys_log"));
        assertThrows(
                IllegalArgumentException.class,
                () -> SysLogPartitionManager.requireSafePartition(null));
    }
}
