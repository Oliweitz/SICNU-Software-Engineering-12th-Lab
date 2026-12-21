package com.example.module.search.document;

import java.util.Locale;

/** 全文检索可检索的业务类型 */
public enum SearchBizType {
    /** 题库（question_bank） */
    QUESTION,
    /** 教学资源（resource） */
    RESOURCE;

    /** ES 文档 id：{@code question:1} / {@code resource:2}，避免不同表主键冲突 */
    public String documentId(Long bizId) {
        return name().toLowerCase(Locale.ROOT) + ":" + bizId;
    }

    /** 解析请求参数中的类型（非法值返回 null，由调用方决定报错或忽略） */
    public static SearchBizType parse(String value) {
        if (value == null) {
            return null;
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        for (SearchBizType type : values()) {
            if (type.name().equals(normalized)) {
                return type;
            }
        }
        return null;
    }
}
