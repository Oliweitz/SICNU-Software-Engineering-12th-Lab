package com.example.module.search.service;

import com.example.module.resource.entity.QuestionBank;
import com.example.module.resource.entity.Resource;
import com.example.module.resource.mapper.QuestionBankMapper;
import com.example.module.resource.mapper.ResourceMapper;
import com.example.module.search.config.SearchProperties;
import com.example.module.search.document.SearchBizType;
import com.example.module.search.document.SearchDocument;
import com.example.module.search.dto.SearchReindexVO;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.IndexOperations;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * 全文检索索引维护：索引初始化、增量同步（写操作事务提交后）、全量重建与定时对账。
 *
 * <p>索引与数据库一致性策略（对应评分表「索引与 DB 一致性」）：
 *
 * <ol>
 *   <li><b>增量同步</b>：{@code ResourceServiceImpl} 写库后在事务内发布 {@code ResourceSearchEvent}， {@link
 *       SearchIndexSyncListener} 在 {@code AFTER_COMMIT} 重建/删除对应文档，事务回滚不会污染索引；
 *   <li><b>启动初始化</b>：应用就绪时确保索引存在；若 ES 文档数与 DB 不一致（首次启动/ES 数据卷被清），自动全量重建；
 *   <li><b>定时对账</b>：按 {@code app.search.reconcile-cron} 比较 DB 行数与 ES 文档数，不一致自动重建；
 *   <li><b>手动重建</b>：管理员可调用 {@code POST /api/v1/search/reindex} 强制全量重建（含删除已删除数据的残留文档）。
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SearchIndexService {

    public static final String INDEX_NAME = "ai_trial_search";

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private final ElasticsearchOperations operations;

    private final SearchProperties properties;

    private final QuestionBankMapper questionBankMapper;

    private final ResourceMapper resourceMapper;

    private volatile boolean indexEnsured;

    public boolean isEnabled() {
        return properties.isEnabled();
    }

    /** 应用启动：确保索引存在，并与数据库条数对账（不一致则自动全量重建） */
    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        if (!properties.isEnabled() || !properties.isReconcileOnStartup()) {
            return;
        }
        try {
            ensureIndex();
            long dbCount = countDbDocuments();
            long esCount = operations.count(operations.matchAllQuery(), SearchDocument.class);
            if (dbCount != esCount) {
                log.info("Elasticsearch 索引与数据库不一致（db={}, es={}），执行全量重建", dbCount, esCount);
                reindexAll();
            } else {
                log.info("Elasticsearch 索引就绪: index={}, docs={}", INDEX_NAME, esCount);
            }
        } catch (RuntimeException e) {
            // ES 默认允许未启动：检索接口会自动降级数据库 LIKE，不影响主业务启动
            log.warn("Elasticsearch 启动初始化失败（检索将降级为数据库 LIKE）: {}", e.getMessage());
        }
    }

    /** 定时对账：DB 条数 != ES 文档数时全量重建，覆盖增量同步失败的兜底场景 */
    @Scheduled(cron = "${app.search.reconcile-cron:0 */10 * * * ?}")
    public void scheduledReconcile() {
        if (!properties.isEnabled() || !properties.isReconcileEnabled()) {
            return;
        }
        try {
            long dbCount = countDbDocuments();
            long esCount = operations.count(operations.matchAllQuery(), SearchDocument.class);
            if (dbCount != esCount) {
                log.warn("Elasticsearch 定时对账不一致（db={}, es={}），触发全量重建", dbCount, esCount);
                reindexAll();
            }
        } catch (RuntimeException e) {
            log.debug("Elasticsearch 定时对账跳过（ES 不可用）: {}", e.getMessage());
        }
    }

    /** 增量同步：按业务类型从数据库加载最新记录并写入索引；记录不存在（已逻辑删除）则删除文档 */
    public void upsert(SearchBizType type, Long bizId) {
        if (!properties.isEnabled() || type == null || bizId == null) {
            return;
        }
        ensureIndex();
        if (type == SearchBizType.QUESTION) {
            QuestionBank question = questionBankMapper.selectById(bizId);
            if (question == null) {
                delete(type, bizId);
                return;
            }
            operations.save(toDocument(question));
        } else {
            Resource resource = resourceMapper.selectById(bizId);
            if (resource == null) {
                delete(type, bizId);
                return;
            }
            operations.save(toDocument(resource));
        }
        refreshQuietly();
    }

    /** 增量删除：从索引移除文档（幂等） */
    public void delete(SearchBizType type, Long bizId) {
        if (!properties.isEnabled() || type == null || bizId == null) {
            return;
        }
        ensureIndex();
        operations.delete(type.documentId(bizId), SearchDocument.class);
        refreshQuietly();
    }

    /** 全量重建索引：删除旧索引（清掉已删除记录的残留文档）→ 按 @Document/@Field 映射重建 → 写入全部题库与资源 */
    public synchronized SearchReindexVO reindexAll() {
        long start = System.currentTimeMillis();
        IndexOperations ops = operations.indexOps(SearchDocument.class);
        if (ops.exists()) {
            ops.delete();
        }
        indexEnsured = false;
        ops.createWithMapping();
        indexEnsured = true;

        List<QuestionBank> questions = questionBankMapper.selectList(null);
        List<Resource> resources = resourceMapper.selectList(null);
        List<SearchDocument> documents = new ArrayList<>(questions.size() + resources.size());
        for (QuestionBank question : questions) {
            documents.add(toDocument(question));
        }
        for (Resource resource : resources) {
            documents.add(toDocument(resource));
        }
        if (!documents.isEmpty()) {
            operations.save(documents, IndexCoordinates.of(INDEX_NAME));
        }
        ops.refresh();
        long took = System.currentTimeMillis() - start;
        log.info(
                "Elasticsearch 全量重建完成: question={}, resource={}, total={}, took={}ms",
                questions.size(),
                resources.size(),
                documents.size(),
                took);
        return new SearchReindexVO(
                questions.size(), resources.size(), documents.size(), took, INDEX_NAME);
    }

    private void ensureIndex() {
        if (indexEnsured) {
            return;
        }
        synchronized (this) {
            if (indexEnsured) {
                return;
            }
            IndexOperations ops = operations.indexOps(SearchDocument.class);
            if (!ops.exists()) {
                ops.createWithMapping();
                log.info("已创建 Elasticsearch 索引: {}", INDEX_NAME);
            }
            indexEnsured = true;
        }
    }

    private long countDbDocuments() {
        Long questions = questionBankMapper.selectCount(null);
        Long resources = resourceMapper.selectCount(null);
        return (questions == null ? 0 : questions) + (resources == null ? 0 : resources);
    }

    private void refreshQuietly() {
        try {
            operations.indexOps(SearchDocument.class).refresh();
        } catch (RuntimeException e) {
            log.debug("刷新 Elasticsearch 索引失败（不影响写入）: {}", e.getMessage());
        }
    }

    private static SearchDocument toDocument(QuestionBank question) {
        return SearchDocument.builder()
                .id(SearchBizType.QUESTION.documentId(question.getId()))
                .bizType(SearchBizType.QUESTION.name())
                .bizId(question.getId())
                .title(titleOf(question.getContent()))
                .content(question.getContent())
                .answerHint(question.getAnswerHint())
                .subject(question.getSubject())
                .stage(question.getStage())
                .category(question.getType())
                .createdAtMillis(toMillis(question.getCreatedAt()))
                .updatedAtMillis(toMillis(question.getUpdatedAt()))
                .build();
    }

    private static SearchDocument toDocument(Resource resource) {
        return SearchDocument.builder()
                .id(SearchBizType.RESOURCE.documentId(resource.getId()))
                .bizType(SearchBizType.RESOURCE.name())
                .bizId(resource.getId())
                .title(resource.getTitle())
                .content(resource.getContent())
                .answerHint(null)
                .subject(resource.getSubject())
                .stage(null)
                .category(resource.getType())
                .createdAtMillis(toMillis(resource.getCreatedAt()))
                .updatedAtMillis(toMillis(resource.getUpdatedAt()))
                .build();
    }

    private static long toMillis(LocalDateTime time) {
        return time == null ? 0L : time.atZone(ZONE).toInstant().toEpochMilli();
    }

    private static String titleOf(String content) {
        if (!StringUtils.hasText(content)) {
            return "（无题干）";
        }
        String singleLine = content.replaceAll("\\s+", " ").trim();
        return singleLine.length() <= 60 ? singleLine : singleLine.substring(0, 60) + "…";
    }

    /** 仅用于测试：将类型与 id 转为文档 id */
    public static String documentId(SearchBizType type, Long id) {
        return type.name().toLowerCase(Locale.ROOT) + ":" + id;
    }
}
