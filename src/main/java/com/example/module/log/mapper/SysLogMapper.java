package com.example.module.log.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.module.log.dto.SlowApiStatsVO;
import com.example.module.log.dto.SlowEndpointVO;
import com.example.module.log.entity.SysLog;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 系统日志 Mapper（仅追加查询，不提供更新 / 删除的业务入口） */
public interface SysLogMapper extends BaseMapper<SysLog> {

    /** 窗口内全部请求的耗时百分位（MySQL 8 窗口函数：按耗时排序后取 CEIL(n*p) 位） */
    @Select(
            """
            SELECT COUNT(*) AS totalRequests,
                   ROUND(AVG(duration_ms), 1) AS avgMs,
                   MAX(duration_ms) AS maxMs,
                   MAX(CASE WHEN rn = CEIL(cnt * 0.50) THEN duration_ms END) AS p50,
                   MAX(CASE WHEN rn = CEIL(cnt * 0.95) THEN duration_ms END) AS p95,
                   MAX(CASE WHEN rn = CEIL(cnt * 0.99) THEN duration_ms END) AS p99
              FROM (
                    SELECT duration_ms,
                           ROW_NUMBER() OVER (ORDER BY duration_ms) AS rn,
                           COUNT(*) OVER () AS cnt
                      FROM sys_log
                     WHERE created_at >= #{from}
                       AND duration_ms IS NOT NULL
                   ) t
            """)
    SlowApiStatsVO selectDurationStats(@Param("from") LocalDateTime from);

    /** 各请求路径的耗时统计（按 P99 降序取 TopN） */
    @Select(
            """
            SELECT uri AS uri,
                   COUNT(*) AS requestCount,
                   ROUND(AVG(duration_ms), 1) AS avgMs,
                   MAX(duration_ms) AS maxMs,
                   MAX(CASE WHEN rn = CEIL(cnt * 0.95) THEN duration_ms END) AS p95,
                   MAX(CASE WHEN rn = CEIL(cnt * 0.99) THEN duration_ms END) AS p99
              FROM (
                    SELECT uri, duration_ms,
                           ROW_NUMBER() OVER (PARTITION BY uri ORDER BY duration_ms) AS rn,
                           COUNT(*) OVER (PARTITION BY uri) AS cnt
                      FROM sys_log
                     WHERE created_at >= #{from}
                       AND duration_ms IS NOT NULL
                       AND uri IS NOT NULL
                       AND uri <> ''
                   ) t
             GROUP BY uri
             ORDER BY p99 DESC, maxMs DESC
             LIMIT #{top}
            """)
    List<SlowEndpointVO> selectSlowEndpoints(
            @Param("from") LocalDateTime from, @Param("top") int top);

    /**
     * 批量写入系统日志
     *
     * <p>使用 {@code ON DUPLICATE KEY UPDATE} 保持 event_id + created_at 唯一键下的幂等语义：
     * 重复投递的记录视为已写入，不抛异常也不中断整批。
     */
    @Insert({
        "<script>",
        "INSERT INTO sys_log (event_id, log_type, log_level, module, action, trace_id,",
        " instance_id, user_id, username, ip, method, uri, params, http_status, result_code,",
        " success, duration_ms, error_message, user_agent, created_at) VALUES ",
        "<foreach collection='list' item='e' separator=','>",
        "(#{e.eventId}, #{e.logType}, #{e.logLevel}, #{e.module}, #{e.action}, #{e.traceId},",
        " #{e.instanceId}, #{e.userId}, #{e.username}, #{e.ip}, #{e.method}, #{e.uri},",
        " #{e.params}, #{e.httpStatus}, #{e.resultCode}, #{e.success}, #{e.durationMs},",
        " #{e.errorMessage}, #{e.userAgent}, #{e.createdAt})",
        "</foreach>",
        "ON DUPLICATE KEY UPDATE event_id = VALUES(event_id)",
        "</script>"
    })
    int insertBatch(@Param("list") List<SysLog> list);
}
