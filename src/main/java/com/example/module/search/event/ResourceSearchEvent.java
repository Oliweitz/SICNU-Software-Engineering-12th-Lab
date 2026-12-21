package com.example.module.search.event;

import com.example.module.search.document.SearchBizType;

/**
 * 题库/资源变更事件（Spring 应用事件）
 *
 * <p>由 {@code ResourceServiceImpl} 在写库事务内发布，{@code SearchIndexSyncListener} 通过
 * {@code @TransactionalEventListener(AFTER_COMMIT)} 在事务提交后同步 ES，避免事务回滚却写入了索引。
 *
 * @param bizType 业务类型
 * @param bizId 业务主键
 * @param deleted true=删除（从索引移除），false=新增/更新（重建文档）
 */
public record ResourceSearchEvent(SearchBizType bizType, Long bizId, boolean deleted) {}
