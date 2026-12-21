package com.example.module.search.controller;

import com.example.common.Result;
import com.example.module.search.dto.SearchQuery;
import com.example.module.search.dto.SearchReindexVO;
import com.example.module.search.dto.SearchResponseVO;
import com.example.module.search.service.SearchIndexService;
import com.example.module.search.service.SearchService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 全文检索接口（Elasticsearch）
 *
 * <ul>
 *   <li>{@code GET /api/v1/search}：题库 + 资源全文检索（multi_match 相关性排序 + search_after 深分页）， 任何拥有 {@code
 *       resource:read} 的已登录用户可用；
 *   <li>{@code POST /api/v1/search/reindex}：全量重建索引（管理员 {@code resource:manage}）。
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/search")
@RequiredArgsConstructor
public class SearchController {

    private final SearchService searchService;

    private final SearchIndexService searchIndexService;

    @GetMapping
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).RESOURCE_READ)")
    public Result<SearchResponseVO> search(SearchQuery query) {
        return Result.ok(searchService.search(query));
    }

    @PostMapping("/reindex")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).RESOURCE_MANAGE)")
    public Result<SearchReindexVO> reindex() {
        return Result.ok(searchIndexService.reindexAll());
    }
}
