package com.example.module.log.service;

import com.example.common.PageResult;
import com.example.module.log.dto.LogExportRow;
import com.example.module.log.dto.LogQuery;
import com.example.module.log.dto.LogSummaryVO;
import com.example.module.log.dto.LogVO;
import com.example.module.log.dto.SlowApiStatsVO;
import com.example.module.log.entity.SysLog;
import java.util.List;

/**
 * 系统日志服务（见 docs/技术方案.md §7 日志中心）
 *
 * <p>写入路径由 {@code OperationLogAspect} 统一调用，异步落库；查询路径只允许管理员 （权限码 {@code
 * log:read}）访问。日志表仅追加，不提供修改与删除接口。
 */
public interface LogService {

    /** 异步写入一条日志；失败只输出应用日志，不影响业务请求 */
    void record(SysLog log);

    /** 分页查询日志 */
    PageResult<LogVO> pageLogs(LogQuery query);

    /** 日志详情 */
    LogVO getDetail(Long id);

    /** 日志统计卡片 */
    LogSummaryVO summary();

    /** 慢接口统计：近 hours 小时 P50/P95/P99 + 最慢接口 TopN */
    SlowApiStatsVO slowStats(int hours, int top);

    /**
     * 按当前筛选条件导出日志（最多 10000 条，按时间倒序）
     *
     * <p>返回已带字典中文标签与脱敏处理的行数据，由 Controller 用 EasyExcel 写出。
     */
    List<LogExportRow> exportRows(LogQuery query);
}
