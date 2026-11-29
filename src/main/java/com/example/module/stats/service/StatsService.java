package com.example.module.stats.service;

import com.example.module.stats.dto.ClassStatsVO;
import com.example.module.stats.dto.GlobalStatsVO;
import com.example.module.stats.dto.ScoreExportRow;
import com.example.module.stats.dto.StudentStatsVO;
import com.example.security.LoginUser;
import java.util.List;

/**
 * 统计分析服务（只读，不拥有业务表）
 *
 * <p>数据来源：clazz / clazz_student / task / trial / evaluation_report / review 的跨模块只读查询。 权限由
 * Controller 的 @PreAuthorize 与 Service 的数据范围校验共同保证。
 */
public interface StatsService {

    /** 班级看板：概览、维度均分、排行榜、批阅统计 */
    ClassStatsVO classStats(Long clazzId, LoginUser current);

    /** 学生个人统计与进步曲线 */
    StudentStatsVO studentStats(Long studentId, LoginUser current);

    /** 管理员全局统计 */
    GlobalStatsVO globalStats();

    /** 班级成绩导出数据（按排行榜顺序） */
    List<ScoreExportRow> classScoreRows(Long clazzId, LoginUser current);
}
