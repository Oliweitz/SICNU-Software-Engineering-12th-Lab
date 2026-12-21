package com.example.module.search.dto;

/** 全量重建索引结果 */
public record SearchReindexVO(
        int questionCount, int resourceCount, int totalCount, long tookMillis, String indexName) {}
