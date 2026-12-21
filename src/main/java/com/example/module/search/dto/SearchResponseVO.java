package com.example.module.search.dto;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 全文检索响应（search_after 深分页） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SearchResponseVO {

    /** 命中总数（ES track_total_hits 上限内为精确值） */
    private long total;

    private int pageSize;

    private List<SearchItemVO> items;

    /** 是否还有下一页 */
    private boolean hasMore;

    /** 下一页游标（原样回传 searchAfter 参数；无下一页为 null） */
    private String searchAfter;

    /** 生效的引擎：ELASTICSEARCH（正常）/ DB_FALLBACK（ES 不可用时降级数据库 LIKE） */
    private String engine;

    /** 本次查询耗时（毫秒） */
    private long tookMillis;
}
