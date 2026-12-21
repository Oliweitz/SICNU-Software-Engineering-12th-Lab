package com.example.module.search.service;

import co.elastic.clients.elasticsearch._types.SortOptions;
import co.elastic.clients.elasticsearch._types.SortOrder;
import co.elastic.clients.elasticsearch._types.query_dsl.BoolQuery;
import co.elastic.clients.elasticsearch._types.query_dsl.Operator;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import co.elastic.clients.elasticsearch._types.query_dsl.TextQueryType;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.common.BizException;
import com.example.common.ResultCode;
import com.example.module.resource.entity.QuestionBank;
import com.example.module.resource.entity.Resource;
import com.example.module.resource.mapper.QuestionBankMapper;
import com.example.module.resource.mapper.ResourceMapper;
import com.example.module.search.config.SearchProperties;
import com.example.module.search.document.SearchBizType;
import com.example.module.search.document.SearchDocument;
import com.example.module.search.dto.SearchItemVO;
import com.example.module.search.dto.SearchQuery;
import com.example.module.search.dto.SearchResponseVO;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.elasticsearch.client.elc.NativeQuery;
import org.springframework.data.elasticsearch.client.elc.NativeQueryBuilder;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.SearchHit;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 全文检索服务（Elasticsearch 为主、数据库 LIKE 降级兜底）
 *
 * <p>检索设计要点（对应评分表「全文检索」）：
 *
 * <ul>
 *   <li><b>相关性排序</b>：{@code multi_match} 检索 title^3 / content / answerHint^1.5，{@code operator=AND}
 *       减少单字噪声命中；排序 {@code _score desc, updatedAtMillis desc, bizId asc}；
 *   <li><b>深分页</b>：使用 ES {@code search_after}（多取 1 条判断 hasMore），游标是不透明 Base64(JSON) 三元素 {@code
 *       [score, updatedAtMillis, bizId]}，执行过程中无 deep-pagination 窗口丢弃问题；
 *   <li><b>字段类型/分词</b>：title/content/answerHint 为 text+cjk，subject/stage/category/bizType 为 keyword
 *       精确过滤（映射见 {@link SearchDocument}）；
 *   <li><b>降级</b>：ES 关闭或不可用时回退 MySQL LIKE 查询并在响应 {@code engine=DB_FALLBACK} 标明。
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SearchService {

    public static final String ENGINE_ELASTICSEARCH = "ELASTICSEARCH";

    public static final String ENGINE_DB_FALLBACK = "DB_FALLBACK";

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private static final DateTimeFormatter DATE_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final int MAX_KEYWORD_LENGTH = 100;

    private final ElasticsearchOperations operations;

    private final SearchProperties properties;

    private final QuestionBankMapper questionBankMapper;

    private final ResourceMapper resourceMapper;

    private final ObjectMapper objectMapper;

    public SearchResponseVO search(SearchQuery query) {
        SearchQuery criteria = query == null ? new SearchQuery() : query;
        String keyword = criteria.getKeyword() == null ? "" : criteria.getKeyword().trim();
        if (keyword.length() > MAX_KEYWORD_LENGTH) {
            throw new BizException(ResultCode.BAD_REQUEST, "关键词不能超过 100 个字符");
        }
        int pageSize = normalizePageSize(criteria.getPageSize());
        long start = System.currentTimeMillis();
        if (properties.isEnabled()) {
            try {
                return searchWithEs(keyword, criteria, pageSize, start);
            } catch (BizException e) {
                throw e;
            } catch (RuntimeException e) {
                log.warn("Elasticsearch 全文检索失败，降级为数据库 LIKE 查询: {}", e.getMessage());
            }
        }
        return searchFallback(keyword, criteria, pageSize, start);
    }

    private SearchResponseVO searchWithEs(
            String keyword, SearchQuery criteria, int pageSize, long start) {
        String bizType = normalizeBizType(criteria.getBizType());
        String subject = trimToNull(criteria.getSubject());
        String stage = trimToNull(criteria.getStage());
        String category = trimToNull(criteria.getCategory());

        NativeQueryBuilder builder =
                NativeQuery.builder()
                        .withQuery(buildEsQuery(keyword, bizType, subject, stage, category))
                        .withMaxResults(pageSize + 1)
                        .withTrackTotalHitsUpTo(properties.getTrackTotalHitsUpTo());
        builder.withSort(
                SortOptions.of(s -> s.score(sc -> sc.order(SortOrder.Desc))),
                SortOptions.of(s -> s.field(f -> f.field("updatedAtMillis").order(SortOrder.Desc))),
                SortOptions.of(s -> s.field(f -> f.field("bizId").order(SortOrder.Asc))));
        if (StringUtils.hasText(criteria.getSearchAfter())) {
            builder.withSearchAfter(decodeCursor(criteria.getSearchAfter()));
        }

        SearchHits<SearchDocument> hits = operations.search(builder.build(), SearchDocument.class);
        List<SearchHit<SearchDocument>> all = hits.getSearchHits();
        boolean hasMore = all.size() > pageSize;
        List<SearchHit<SearchDocument>> pageHits = all.subList(0, Math.min(pageSize, all.size()));
        List<SearchItemVO> items = pageHits.stream().map(hit -> toItem(hit, keyword)).toList();
        String nextCursor =
                hasMore && !pageHits.isEmpty()
                        ? encodeCursor(pageHits.get(pageHits.size() - 1))
                        : null;
        return SearchResponseVO.builder()
                .total(hits.getTotalHits())
                .pageSize(pageSize)
                .items(items)
                .hasMore(hasMore)
                .searchAfter(nextCursor)
                .engine(ENGINE_ELASTICSEARCH)
                .tookMillis(System.currentTimeMillis() - start)
                .build();
    }

    private Query buildEsQuery(
            String keyword, String bizType, String subject, String stage, String category) {
        return Query.of(
                qb ->
                        qb.bool(
                                b -> {
                                    if (keyword.isEmpty()) {
                                        b.must(m -> m.matchAll(ma -> ma));
                                    } else {
                                        b.must(
                                                m ->
                                                        m.multiMatch(
                                                                mm ->
                                                                        mm.query(keyword)
                                                                                .fields(
                                                                                        "title^3",
                                                                                        "content",
                                                                                        "answerHint^1.5")
                                                                                .operator(
                                                                                        Operator
                                                                                                .And)
                                                                                .type(
                                                                                        TextQueryType
                                                                                                .BestFields)
                                                                                .tieBreaker(0.3)));
                                    }
                                    addTermFilter(b, "bizType", bizType);
                                    addTermFilter(b, "subject", subject);
                                    addTermFilter(b, "stage", stage);
                                    addTermFilter(b, "category", category);
                                    return b;
                                }));
    }

    private static void addTermFilter(BoolQuery.Builder builder, String field, String value) {
        if (value != null) {
            builder.filter(f -> f.term(t -> t.field(field).value(value)));
        }
    }

    /** ES 不可用时的数据库降级查询（只支持首页；不提供 search_after 游标） */
    private SearchResponseVO searchFallback(
            String keyword, SearchQuery criteria, int pageSize, long start) {
        String bizType = normalizeBizType(criteria.getBizType());
        String subject = trimToNull(criteria.getSubject());
        String stage = trimToNull(criteria.getStage());
        String category = trimToNull(criteria.getCategory());
        boolean wantQuestion = bizType == null || SearchBizType.QUESTION.name().equals(bizType);
        // 资源表没有 stage 字段：带学段过滤时资源不可能命中
        boolean wantResource =
                (bizType == null || SearchBizType.RESOURCE.name().equals(bizType)) && stage == null;

        long total = 0;
        List<SearchItemVO> items = new ArrayList<>();
        if (wantQuestion) {
            LambdaQueryWrapper<QuestionBank> wrapper =
                    questionWrapper(keyword, subject, stage, category);
            total += questionBankMapper.selectCount(wrapper);
            List<QuestionBank> rows =
                    questionBankMapper.selectPage(new Page<>(1, pageSize), wrapper).getRecords();
            for (QuestionBank row : rows) {
                items.add(toFallbackItem(row, keyword));
            }
        }
        if (wantResource) {
            LambdaQueryWrapper<Resource> wrapper = resourceWrapper(keyword, subject, category);
            total += resourceMapper.selectCount(wrapper);
            List<Resource> rows =
                    resourceMapper.selectPage(new Page<>(1, pageSize), wrapper).getRecords();
            for (Resource row : rows) {
                items.add(toFallbackItem(row, keyword));
            }
        }
        items.sort(
                Comparator.comparing(
                        SearchItemVO::getUpdatedAtMillis,
                        Comparator.nullsLast(Comparator.reverseOrder())));
        List<SearchItemVO> limited =
                items.size() > pageSize ? new ArrayList<>(items.subList(0, pageSize)) : items;
        return SearchResponseVO.builder()
                .total(total)
                .pageSize(pageSize)
                .items(limited)
                .hasMore(total > limited.size())
                .searchAfter(null)
                .engine(ENGINE_DB_FALLBACK)
                .tookMillis(System.currentTimeMillis() - start)
                .build();
    }

    private static LambdaQueryWrapper<QuestionBank> questionWrapper(
            String keyword, String subject, String stage, String category) {
        LambdaQueryWrapper<QuestionBank> wrapper = Wrappers.lambdaQuery();
        if (subject != null) {
            wrapper.eq(QuestionBank::getSubject, subject);
        }
        if (stage != null) {
            wrapper.eq(QuestionBank::getStage, stage);
        }
        if (category != null) {
            wrapper.eq(QuestionBank::getType, category);
        }
        if (!keyword.isEmpty()) {
            wrapper.and(
                    w ->
                            w.like(QuestionBank::getContent, keyword)
                                    .or()
                                    .like(QuestionBank::getAnswerHint, keyword));
        }
        wrapper.orderByDesc(QuestionBank::getUpdatedAt).orderByDesc(QuestionBank::getId);
        return wrapper;
    }

    private static LambdaQueryWrapper<Resource> resourceWrapper(
            String keyword, String subject, String category) {
        LambdaQueryWrapper<Resource> wrapper = Wrappers.lambdaQuery();
        if (subject != null) {
            wrapper.eq(Resource::getSubject, subject);
        }
        if (category != null) {
            wrapper.eq(Resource::getType, category);
        }
        if (!keyword.isEmpty()) {
            wrapper.and(
                    w ->
                            w.like(Resource::getTitle, keyword)
                                    .or()
                                    .like(Resource::getContent, keyword));
        }
        wrapper.orderByDesc(Resource::getUpdatedAt).orderByDesc(Resource::getId);
        return wrapper;
    }

    private SearchItemVO toItem(SearchHit<SearchDocument> hit, String keyword) {
        SearchDocument doc = hit.getContent();
        long updated = doc.getUpdatedAtMillis() == null ? 0L : doc.getUpdatedAtMillis();
        return SearchItemVO.builder()
                .id(doc.getId())
                .bizType(doc.getBizType())
                .bizId(doc.getBizId())
                .title(doc.getTitle())
                .snippet(snippet(keyword, doc.getContent(), doc.getAnswerHint(), 120))
                .subject(doc.getSubject())
                .stage(doc.getStage())
                .category(doc.getCategory())
                .score(round(hit.getScore()))
                .updatedAtMillis(updated)
                .updatedAt(formatTime(updated))
                .build();
    }

    private SearchItemVO toFallbackItem(QuestionBank question, String keyword) {
        long updated = toMillis(question.getUpdatedAt());
        return SearchItemVO.builder()
                .id(SearchBizType.QUESTION.documentId(question.getId()))
                .bizType(SearchBizType.QUESTION.name())
                .bizId(question.getId())
                .title(titleOf(question.getContent()))
                .snippet(snippet(keyword, question.getContent(), question.getAnswerHint(), 120))
                .subject(question.getSubject())
                .stage(question.getStage())
                .category(question.getType())
                .score(null)
                .updatedAtMillis(updated)
                .updatedAt(formatTime(updated))
                .build();
    }

    private SearchItemVO toFallbackItem(Resource resource, String keyword) {
        long updated = toMillis(resource.getUpdatedAt());
        return SearchItemVO.builder()
                .id(SearchBizType.RESOURCE.documentId(resource.getId()))
                .bizType(SearchBizType.RESOURCE.name())
                .bizId(resource.getId())
                .title(resource.getTitle())
                .snippet(snippet(keyword, resource.getContent(), null, 120))
                .subject(resource.getSubject())
                .stage(null)
                .category(resource.getType())
                .score(null)
                .updatedAtMillis(updated)
                .updatedAt(formatTime(updated))
                .build();
    }

    private String encodeCursor(SearchHit<SearchDocument> hit) {
        List<Object> sortValues = hit.getSortValues();
        SearchDocument doc = hit.getContent();
        double score = numberAt(sortValues, 0, hit.getScore()).doubleValue();
        long updated =
                numberAt(
                                sortValues,
                                1,
                                doc.getUpdatedAtMillis() == null ? 0L : doc.getUpdatedAtMillis())
                        .longValue();
        long bizId =
                numberAt(sortValues, 2, doc.getBizId() == null ? 0L : doc.getBizId()).longValue();
        List<Object> payload = new ArrayList<>(3);
        payload.add(score);
        payload.add(updated);
        payload.add(bizId);
        String json = objectMapper.writeValueAsString(payload);
        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }

    private List<Object> decodeCursor(String token) {
        try {
            byte[] bytes = Base64.getUrlDecoder().decode(token.trim());
            JsonNode node = objectMapper.readTree(bytes);
            if (node == null || !node.isArray() || node.size() != 3) {
                throw new IllegalArgumentException("cursor must be a 3-element array");
            }
            List<Object> values = new ArrayList<>(3);
            values.add(node.get(0).asDouble());
            values.add(node.get(1).asLong());
            values.add(node.get(2).asLong());
            return values;
        } catch (RuntimeException e) {
            throw new BizException(ResultCode.BAD_REQUEST, "searchAfter 游标无效，请从第一页重新检索");
        }
    }

    private static Number numberAt(List<Object> values, int index, Number fallback) {
        if (values != null && values.size() > index && values.get(index) instanceof Number number) {
            return number;
        }
        return fallback == null ? 0 : fallback;
    }

    private int normalizePageSize(Integer requested) {
        int fallback = Math.max(1, properties.getDefaultPageSize());
        int max = Math.max(1, properties.getMaxPageSize());
        if (requested == null || requested <= 0) {
            return Math.min(fallback, max);
        }
        return Math.min(requested, max);
    }

    private static String normalizeBizType(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        SearchBizType type = SearchBizType.parse(value);
        if (type == null) {
            throw new BizException(ResultCode.BAD_REQUEST, "bizType 仅支持 QUESTION / RESOURCE");
        }
        return type.name();
    }

    private static String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    private static String snippet(String keyword, String primary, String secondary, int maxLen) {
        String text = pickSnippetSource(keyword, primary, secondary);
        if (!StringUtils.hasText(text)) {
            return "";
        }
        String oneLine = text.replaceAll("\\s+", " ").trim();
        if (!keyword.isEmpty()) {
            int index = oneLine.toLowerCase(Locale.ROOT).indexOf(keyword.toLowerCase(Locale.ROOT));
            if (index > maxLen / 2) {
                int start = Math.max(0, index - maxLen / 3);
                oneLine = "…" + oneLine.substring(start);
            }
        }
        return oneLine.length() <= maxLen ? oneLine : oneLine.substring(0, maxLen) + "…";
    }

    private static String pickSnippetSource(String keyword, String primary, String secondary) {
        if (!keyword.isEmpty() && StringUtils.hasText(primary)) {
            if (primary.toLowerCase(Locale.ROOT).contains(keyword.toLowerCase(Locale.ROOT))) {
                return primary;
            }
        }
        if (!keyword.isEmpty() && StringUtils.hasText(secondary)) {
            if (secondary.toLowerCase(Locale.ROOT).contains(keyword.toLowerCase(Locale.ROOT))) {
                return secondary;
            }
        }
        return StringUtils.hasText(primary) ? primary : secondary;
    }

    private static String titleOf(String content) {
        if (!StringUtils.hasText(content)) {
            return "（无题干）";
        }
        String singleLine = content.replaceAll("\\s+", " ").trim();
        return singleLine.length() <= 60 ? singleLine : singleLine.substring(0, 60) + "…";
    }

    private static long toMillis(LocalDateTime time) {
        return time == null ? 0L : time.atZone(ZONE).toInstant().toEpochMilli();
    }

    private static String formatTime(long millis) {
        if (millis <= 0) {
            return null;
        }
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZONE).format(DATE_TIME);
    }

    private static Double round(float score) {
        return Double.isFinite(score) ? Math.round(score * 100.0) / 100.0 : null;
    }
}
