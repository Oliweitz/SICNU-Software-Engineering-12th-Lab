package com.example.module.search.service;

import com.example.module.search.event.ResourceSearchEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 题库/资源写操作与 ES 索引的增量同步：仅在数据库事务成功提交后执行。
 *
 * <p>同步失败只记录 WARN 不抛给业务（写库已经成功）；{@link SearchIndexService} 的启动对账、定时对账与手动重建 会兜底修复。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SearchIndexSyncListener {

    private final SearchIndexService indexService;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onResourceSearchEvent(ResourceSearchEvent event) {
        if (event == null || event.bizId() == null || !indexService.isEnabled()) {
            return;
        }
        try {
            if (event.deleted()) {
                indexService.delete(event.bizType(), event.bizId());
            } else {
                indexService.upsert(event.bizType(), event.bizId());
            }
        } catch (RuntimeException e) {
            log.warn(
                    "Elasticsearch 增量同步失败（将由定时对账/手动重建兜底）: type={}, id={}, reason={}",
                    event.bizType(),
                    event.bizId(),
                    e.getMessage());
        }
    }
}
