package com.example.module.search.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.common.BizException;
import com.example.module.resource.entity.QuestionBank;
import com.example.module.resource.entity.Resource;
import com.example.module.resource.mapper.QuestionBankMapper;
import com.example.module.resource.mapper.ResourceMapper;
import com.example.module.search.config.SearchProperties;
import com.example.module.search.dto.SearchQuery;
import com.example.module.search.dto.SearchResponseVO;
import java.lang.reflect.Proxy;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import tools.jackson.databind.ObjectMapper;

/** ES 关闭/不可用时的数据库降级检索与查询参数校验（不依赖真实 ES） */
class SearchServiceFallbackTest {

    private final SearchProperties properties = new SearchProperties();

    private final SearchService service = newService();

    @Test
    @DisplayName("ES 关闭时降级数据库 LIKE：合并题库与资源、按更新时间倒序、engine=DB_FALLBACK")
    void fallsBackToDatabaseSearch() {
        properties.setEnabled(false);

        SearchResponseVO response = service.search(new SearchQuery());

        assertEquals(SearchService.ENGINE_DB_FALLBACK, response.getEngine());
        assertEquals(3, response.getTotal());
        assertEquals(3, response.getItems().size());
        assertEquals("RESOURCE", response.getItems().get(0).getBizType());
        assertEquals("QUESTION", response.getItems().get(1).getBizType());
        assertNull(response.getSearchAfter(), "数据库降级不提供 search_after 游标");
        assertTrue(response.getTookMillis() >= 0);
    }

    @Test
    @DisplayName("按 bizType 过滤只返回对应类型；关键词透传到数据库 LIKE")
    void filtersByBizTypeAndKeyword() {
        properties.setEnabled(false);
        SearchQuery query = new SearchQuery();
        query.setBizType("RESOURCE");
        query.setKeyword("分数");
        query.setPageSize(1);

        SearchResponseVO response = service.search(query);

        assertEquals(1, response.getTotal());
        assertEquals("RESOURCE", response.getItems().get(0).getBizType());
        assertTrue(response.getItems().get(0).getSnippet().contains("分数"));
    }

    @Test
    @DisplayName("非法 bizType / 超长关键词：参数校验返回 400 业务异常")
    void rejectsInvalidQueryParameters() {
        properties.setEnabled(false);
        SearchQuery badType = new SearchQuery();
        badType.setBizType("UNKNOWN");
        assertThrows(BizException.class, () -> service.search(badType));

        SearchQuery longKeyword = new SearchQuery();
        longKeyword.setKeyword("分".repeat(101));
        assertThrows(BizException.class, () -> service.search(longKeyword));
    }

    @Test
    @DisplayName("pageSize 缺省取 10、超过上限收敛到 max-page-size")
    void clampsPageSize() {
        properties.setEnabled(false);
        properties.setMaxPageSize(2);
        SearchQuery query = new SearchQuery();
        query.setPageSize(100);

        SearchResponseVO response = service.search(query);

        assertEquals(2, response.getPageSize());
        assertEquals(2, response.getItems().size());
        assertTrue(response.isHasMore());
    }

    private SearchService newService() {
        QuestionBankMapper questionMapper =
                proxy(
                        QuestionBankMapper.class,
                        (method, args) -> {
                            if ("selectCount".equals(method)) {
                                return 2L;
                            }
                            if ("selectPage".equals(method)) {
                                Page<QuestionBank> page = castPage(args[0]);
                                page.setRecords(
                                        List.of(
                                                question(2L, "数学结构化题", "2026-12-20 10:00:00"),
                                                question(1L, "分数的初步认识试讲题", "2026-12-18 10:00:00")));
                                return page;
                            }
                            throw new UnsupportedOperationException(method);
                        });
        ResourceMapper resourceMapper =
                proxy(
                        ResourceMapper.class,
                        (method, args) -> {
                            if ("selectCount".equals(method)) {
                                return 1L;
                            }
                            if ("selectPage".equals(method)) {
                                Page<Resource> page = castPage(args[0]);
                                page.setRecords(
                                        List.of(
                                                resource(
                                                        "试讲教案通用模板",
                                                        "围绕分数的意义设计导入与练习",
                                                        "2026-12-21 10:00:00")));
                                return page;
                            }
                            throw new UnsupportedOperationException(method);
                        });
        return new SearchService(
                proxy(ElasticsearchOperations.class, null),
                properties,
                questionMapper,
                resourceMapper,
                new ObjectMapper());
    }

    private static QuestionBank question(Long id, String content, String updatedAt) {
        QuestionBank question = new QuestionBank();
        question.setId(id);
        question.setSubject("MATH");
        question.setStage("PRIMARY");
        question.setType("TRIAL");
        question.setContent(content);
        question.setAnswerHint("答题要点");
        question.setUpdatedAt(LocalDateTime.parse(updatedAt.replace(' ', 'T')));
        question.setCreatedAt(question.getUpdatedAt());
        return question;
    }

    private static Resource resource(String title, String content, String updatedAt) {
        Resource r = new Resource();
        r.setId(1L);
        r.setType("LESSON_PLAN");
        r.setSubject("GENERAL");
        r.setTitle(title);
        r.setContent(content);
        r.setUpdatedAt(LocalDateTime.parse(updatedAt.replace(' ', 'T')));
        r.setCreatedAt(r.getUpdatedAt());
        return r;
    }

    @SuppressWarnings("unchecked")
    private static <T> Page<T> castPage(Object page) {
        return (Page<T>) page;
    }

    private static <T> T proxy(Class<T> type, MethodHandler handler) {
        return type.cast(
                Proxy.newProxyInstance(
                        type.getClassLoader(),
                        new Class<?>[] {type},
                        (proxy, method, args) -> {
                            if (method.getDeclaringClass() == Object.class) {
                                return switch (method.getName()) {
                                    case "toString" -> "test-proxy";
                                    case "hashCode" -> System.identityHashCode(proxy);
                                    case "equals" -> proxy == (args == null ? null : args[0]);
                                    default -> null;
                                };
                            }
                            if (handler == null) {
                                throw new UnsupportedOperationException(
                                        "unexpected call: "
                                                + type.getSimpleName()
                                                + "."
                                                + method.getName());
                            }
                            return handler.handle(method.getName(), args);
                        }));
    }

    @FunctionalInterface
    private interface MethodHandler {
        Object handle(String method, Object[] args);
    }
}
