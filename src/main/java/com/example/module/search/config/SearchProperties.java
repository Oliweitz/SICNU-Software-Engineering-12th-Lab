package com.example.module.search.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** 全文检索配置（{@code app.search.*}） */
@Data
@Component
@ConfigurationProperties(prefix = "app.search")
public class SearchProperties {

    /** 是否启用 Elasticsearch 检索（关闭或 ES 不可用时搜索接口自动降级到数据库 LIKE） */
    private boolean enabled = true;

    /** 默认每页条数 */
    private int defaultPageSize = 10;

    /** 每页上限（search_after 深分页不限制页码，但单页大小有上限） */
    private int maxPageSize = 50;

    /** track_total_hits 上限：超过后 total 为下限值（ES 默认 10000，避免全量计数拖慢查询） */
    private int trackTotalHitsUpTo = 10000;

    /** 是否开启定时对账（DB 条数 != ES 文档数时自动全量重建） */
    private boolean reconcileEnabled = true;

    /** 启动时是否执行索引初始化与条数对账（多实例部署时仅让一个实例开启，避免并发重建索引） */
    private boolean reconcileOnStartup = true;

    /** 定时对账 cron（默认每 10 分钟） */
    private String reconcileCron = "0 */10 * * * ?";
}
