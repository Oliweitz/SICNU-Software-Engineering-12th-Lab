package com.example.module.log;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.alibaba.excel.EasyExcel;
import com.example.module.log.dto.LogExportRow;
import com.example.module.stats.dto.ScoreExportRow;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.util.List;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Excel 导出冒烟测试：EasyExcel 写出的 xlsx 能被 POI 正常打开。
 *
 * <p>用途：锁定 poi / poi-ooxml 5.4.0（CVE-2025-31672 修复版）与 EasyExcel 4.0.3 的兼容性， 防止安全升级破坏日志/成绩导出（见
 * docs/安全漏洞检测报告.md 3.1）。
 */
class ExcelExportSmokeTest {

    @Test
    @DisplayName("日志导出：EasyExcel 写出后可被 POI 5.4.0 正常读取")
    void logExportCompatibleWithPoi5() throws Exception {
        LogExportRow row =
                LogExportRow.builder()
                        .createdAt("2026-12-08 10:00:00")
                        .level("INFO")
                        .type("OPERATION")
                        .module("log")
                        .action("导出系统日志")
                        .username("admin")
                        .ip("127.0.0.1")
                        .method("GET")
                        .uri("/api/v1/logs/export")
                        .httpStatus(200)
                        .resultCode(0)
                        .success("成功")
                        .durationMs(12)
                        .traceId("trace-1")
                        .instanceId("host:8080")
                        .build();

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        EasyExcel.write(out, LogExportRow.class).sheet("系统日志").doWrite(List.of(row));

        try (Workbook workbook = new XSSFWorkbook(new ByteArrayInputStream(out.toByteArray()))) {
            Sheet sheet = workbook.getSheet("系统日志");
            assertNotNull(sheet);
            assertEquals("时间", sheet.getRow(0).getCell(0).getStringCellValue());
            assertEquals("2026-12-08 10:00:00", sheet.getRow(1).getCell(0).getStringCellValue());
            assertEquals("导出系统日志", sheet.getRow(1).getCell(4).getStringCellValue());
            assertEquals("host:8080", sheet.getRow(1).getCell(16).getStringCellValue());
        }
    }

    @Test
    @DisplayName("成绩导出：EasyExcel 写出后可被 POI 5.4.0 正常读取")
    void scoreExportCompatibleWithPoi5() throws Exception {
        ScoreExportRow row =
                ScoreExportRow.builder()
                        .rank(1)
                        .username("20240001")
                        .studentName("王同学")
                        .trialCount(2L)
                        .avgScore(new BigDecimal("88.5"))
                        .bestScore(new BigDecimal("92.0"))
                        .latestScore(new BigDecimal("85.0"))
                        .passRate(new BigDecimal("100.0"))
                        .build();

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        EasyExcel.write(out, ScoreExportRow.class).sheet("班级成绩").doWrite(List.of(row));

        try (Workbook workbook = new XSSFWorkbook(new ByteArrayInputStream(out.toByteArray()))) {
            Sheet sheet = workbook.getSheet("班级成绩");
            assertNotNull(sheet);
            assertEquals("排名", sheet.getRow(0).getCell(0).getStringCellValue());
            assertEquals(1.0, sheet.getRow(1).getCell(0).getNumericCellValue());
            assertEquals("王同学", sheet.getRow(1).getCell(2).getStringCellValue());
            assertEquals(88.5, sheet.getRow(1).getCell(4).getNumericCellValue());
        }
    }
}
