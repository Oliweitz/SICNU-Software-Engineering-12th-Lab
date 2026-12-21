package com.example.module.log.support;

import com.example.module.log.entity.SysLog;
import com.example.module.log.service.LogService;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * sys_log 月度分区维护
 *
 * <p>解决「日志单表无限增长拖垮业务库」与「合规要求保留 6 个月、过期自动清理」两件事：
 *
 * <ul>
 *   <li>启动时 + 每日凌晨：预建「当前月 + N 个月」的月度分区（从 p_max 拆分）；
 *   <li>按 {@code app.log.retention-days}（默认 180 天）DROP 过期分区——删分区不产生大事务， 不会像 DELETE 全表那样锁库；
 *   <li>发生过增删时写一条 SYSTEM 审计日志，清理动作本身也可追溯。
 * </ul>
 *
 * <p>DDL 失败（数据库暂不可用、未执行 V9 迁移）只记录应用日志并等下一轮重试， 绝不影响业务请求。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SysLogPartitionManager {

    private static final String TABLE = "sys_log";

    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyyMM");

    /** 允许维护的分区名：p_history / pYYYYMM / p_max */
    private static final Pattern SAFE_PARTITION = Pattern.compile("^(p_history|p_max|p\\d{6})$");

    private final JdbcTemplate jdbcTemplate;

    private final LogService logService;

    /** 保留天数（默认 180 天，覆盖《网络安全法》不少于 6 个月的要求） */
    @Value("${app.log.retention-days:180}")
    private int retentionDays;

    /** 预建未来几个月（当前月算第 0 个月） */
    @Value("${app.log.partition-ahead-months:2}")
    private int aheadMonths;

    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        maintain();
    }

    /** 每日 03:30 维护（低峰期，DDL 元数据锁影响最小） */
    @Scheduled(cron = "${app.log.partition-cron:0 30 3 * * ?}")
    public void scheduled() {
        maintain();
    }

    /** 预建未来分区 + 清理过期分区；供启动钩子与定时任务共用 */
    public void maintain() {
        try {
            List<PartitionInfo> partitions = listPartitions();
            if (partitions.isEmpty()) {
                log.warn("sys_log 未分区，跳过分区维护（请确认已执行 docs/migration/V9__log_ops.sql）");
                return;
            }
            List<String> created = ensureFuturePartitions(partitions);
            List<String> dropped = dropExpiredPartitions();
            if (!created.isEmpty() || !dropped.isEmpty()) {
                audit(created, dropped);
            }
        } catch (DataAccessException e) {
            // 系统级异常按规范记录 error 并带堆栈；不影响业务请求，下一轮调度自动重试
            log.error("系统日志分区维护失败，下次调度重试（table={}）", TABLE, e);
        }
    }

    private List<PartitionInfo> listPartitions() {
        List<Map<String, Object>> rows =
                jdbcTemplate.queryForList(
                        """
                        SELECT PARTITION_NAME, PARTITION_DESCRIPTION
                          FROM information_schema.PARTITIONS
                         WHERE TABLE_SCHEMA = DATABASE()
                           AND TABLE_NAME = ?
                           AND PARTITION_NAME IS NOT NULL
                         ORDER BY PARTITION_ORDINAL_POSITION
                        """,
                        TABLE);
        List<PartitionInfo> partitions = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            String name = String.valueOf(row.get("PARTITION_NAME"));
            Object description = row.get("PARTITION_DESCRIPTION");
            // MAXVALUE 兜底分区在不同驱动下可能返回 NULL 或字符串 "MAXVALUE"，统一归一为 null
            String normalized = null;
            if (description != null
                    && !"MAXVALUE".equalsIgnoreCase(description.toString().trim())) {
                normalized = description.toString();
            }
            partitions.add(new PartitionInfo(name, normalized));
        }
        return partitions;
    }

    /** 确保「当前月 + aheadMonths」的月度分区存在，返回本次新建的分区名 */
    private List<String> ensureFuturePartitions(List<PartitionInfo> partitions) {
        boolean hasMax = false;
        boolean hasCatchAll = false;
        for (PartitionInfo partition : partitions) {
            if ("p_max".equals(partition.name())) {
                hasMax = true;
            }
            if (partition.description() == null) {
                hasCatchAll = true;
            }
        }
        if (!hasMax && hasCatchAll) {
            log.warn("存在未命名的 MAXVALUE 兜底分区，无法自动拆分，请检查 sys_log 分区结构");
            return List.of();
        }

        Set<String> existing =
                partitions.stream().map(PartitionInfo::name).collect(Collectors.toSet());
        List<String> created = new ArrayList<>();
        YearMonth current = YearMonth.now();
        for (int i = 0; i <= Math.max(0, aheadMonths); i++) {
            YearMonth target = current.plusMonths(i);
            String name = requireSafePartition(partitionName(target));
            if (existing.contains(name)) {
                continue;
            }
            String boundary = upperBound(target);
            if (hasMax) {
                // 从 p_max 拆出目标月份分区；按月升序处理，分区边界保持有序
                jdbcTemplate.execute(
                        "ALTER TABLE "
                                + TABLE
                                + " REORGANIZE PARTITION p_max INTO (PARTITION "
                                + name
                                + " VALUES LESS THAN ('"
                                + boundary
                                + "'), PARTITION p_max VALUES LESS THAN (MAXVALUE))");
            } else {
                jdbcTemplate.execute(
                        "ALTER TABLE "
                                + TABLE
                                + " ADD PARTITION (PARTITION "
                                + name
                                + " VALUES LESS THAN ('"
                                + boundary
                                + "'))");
            }
            existing.add(name);
            created.add(name);
            log.info("sys_log 新建月度分区: {} (< {})", name, boundary);
        }
        return created;
    }

    /** DROP 上界早于「今天 - 保留天数」的月度分区，返回本次删除的分区名 */
    private List<String> dropExpiredPartitions() {
        if (retentionDays <= 0) {
            return List.of();
        }
        LocalDate cutoff = LocalDate.now().minusDays(retentionDays);
        List<String> expired = new ArrayList<>();
        for (PartitionInfo partition : listPartitions()) {
            String name = partition.name();
            if (partition.description() == null || !SAFE_PARTITION.matcher(name).matches()) {
                continue; // p_max / 异常分区一律不动
            }
            LocalDate boundary;
            try {
                String raw = partition.description().replace("'", "").trim();
                // DATETIME 分区边界可能返回 '2027-01-01 00:00:00'，只取日期部分
                boundary = LocalDate.parse(raw.substring(0, 10));
            } catch (RuntimeException e) {
                log.warn("无法解析 sys_log 分区边界，跳过: {}={}", name, partition.description());
                continue;
            }
            if (!boundary.isAfter(cutoff)) {
                expired.add(name);
            }
        }
        if (!expired.isEmpty()) {
            // 真正拼接进 DDL 前再过一遍白名单（pYYYYMM 之外的分区一律拒绝），构成 SQL 注入纵深防御
            String safeNames =
                    expired.stream()
                            .map(SysLogPartitionManager::requireSafePartition)
                            .collect(Collectors.joining(", "));
            jdbcTemplate.execute("ALTER TABLE " + TABLE + " DROP PARTITION " + safeNames);
            log.info("sys_log 清理过期分区（保留 {} 天）: {}", retentionDays, expired);
        }
        return expired;
    }

    /** 二次校验分区名白名单：任何拼进 DDL 的标识符都必须先通过本方法 */
    static String requireSafePartition(String name) {
        if (name == null || !SAFE_PARTITION.matcher(name).matches()) {
            throw new IllegalArgumentException("非法的 sys_log 分区名：" + name);
        }
        return name;
    }

    /** 分区结构变化时记一条 SYSTEM 日志，让「日志被清理」这件事本身可审计 */
    private void audit(List<String> created, List<String> dropped) {
        try {
            SysLog entry = new SysLog();
            entry.setLogType("SYSTEM");
            entry.setLogLevel("INFO");
            entry.setModule("log");
            entry.setAction("日志分区维护");
            entry.setMethod("INTERNAL");
            entry.setUri("internal://log-partition");
            entry.setParams(
                    "{\"created\":"
                            + toJsonArray(created)
                            + ",\"dropped\":"
                            + toJsonArray(dropped)
                            + ",\"retentionDays\":"
                            + retentionDays
                            + "}");
            entry.setHttpStatus(200);
            entry.setResultCode(0);
            entry.setSuccess(1);
            logService.record(entry);
        } catch (RuntimeException e) {
            log.warn("写分区维护审计日志失败（table={}）", TABLE, e);
        }
    }

    private static String toJsonArray(List<String> values) {
        return values.stream()
                .map(v -> "\"" + (SAFE_PARTITION.matcher(v).matches() ? v : "invalid") + "\"")
                .reduce((a, b) -> a + "," + b)
                .map(inner -> "[" + inner + "]")
                .orElse("[]");
    }

    /** 月度分区名：p202612 */
    static String partitionName(YearMonth month) {
        return "p" + month.format(MONTH);
    }

    /** 分区上界（不含）：2026-12 → 2027-01-01 */
    static String upperBound(YearMonth month) {
        return month.plusMonths(1).atDay(1).toString();
    }

    private record PartitionInfo(String name, String description) {}
}
