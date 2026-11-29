package com.example.module.stats.controller;

import com.alibaba.excel.EasyExcel;
import com.example.common.BizException;
import com.example.common.Result;
import com.example.common.ResultCode;
import com.example.module.stats.dto.ClassStatsVO;
import com.example.module.stats.dto.GlobalStatsVO;
import com.example.module.stats.dto.ScoreExportRow;
import com.example.module.stats.dto.StudentStatsVO;
import com.example.module.stats.service.StatsService;
import com.example.security.LoginUser;
import com.example.security.UserContext;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 统计分析接口（UC-T04 / UC-T05 / UC-T06 / UC-S07 / UC-A04，见 docs/技术方案.md §7）
 *
 * <ul>
 *   <li>GET /api/v1/stats/class/{id} —— 班级看板 + 排行榜
 *   <li>GET /api/v1/stats/class/{id}/export —— 班级成绩 Excel 导出
 *   <li>GET /api/v1/stats/student/{id} —— 学生统计与进步曲线
 *   <li>GET /api/v1/stats/global —— 管理员全局统计
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/stats")
@RequiredArgsConstructor
public class StatsController {

    private final StatsService statsService;

    @GetMapping("/class/{id}")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).STATS_CLASS)")
    public Result<ClassStatsVO> classStats(@PathVariable Long id) {
        return Result.ok(statsService.classStats(id, currentUser()));
    }

    @GetMapping("/class/{id}/export")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).STATS_CLASS)")
    public void exportClassScores(@PathVariable Long id, HttpServletResponse response)
            throws IOException {
        List<ScoreExportRow> rows = statsService.classScoreRows(id, currentUser());
        String filename =
                URLEncoder.encode(
                                "班级成绩_" + id + "_" + LocalDate.now() + ".xlsx",
                                StandardCharsets.UTF_8)
                        .replace("+", "%20");
        response.setContentType(
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setHeader("Content-Disposition", "attachment; filename*=UTF-8''" + filename);
        EasyExcel.write(response.getOutputStream(), ScoreExportRow.class)
                .sheet("班级成绩")
                .doWrite(rows);
    }

    @GetMapping("/student/{id}")
    @PreAuthorize(
            "hasAnyAuthority("
                    + "T(com.example.common.constants.PermissionCodes).STATS_SELF,"
                    + "T(com.example.common.constants.PermissionCodes).STATS_CLASS,"
                    + "T(com.example.common.constants.PermissionCodes).STATS_GLOBAL)")
    public Result<StudentStatsVO> studentStats(@PathVariable Long id) {
        return Result.ok(statsService.studentStats(id, currentUser()));
    }

    @GetMapping("/global")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).STATS_GLOBAL)")
    public Result<GlobalStatsVO> globalStats() {
        return Result.ok(statsService.globalStats());
    }

    private LoginUser currentUser() {
        LoginUser current = UserContext.get();
        if (current == null || current.getId() == null) {
            throw new BizException(ResultCode.UNAUTHORIZED, "未登录");
        }
        return current;
    }
}
