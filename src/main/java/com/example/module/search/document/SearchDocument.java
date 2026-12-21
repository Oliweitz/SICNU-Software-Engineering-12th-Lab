package com.example.module.search.document;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.elasticsearch.annotations.Document;
import org.springframework.data.elasticsearch.annotations.Field;
import org.springframework.data.elasticsearch.annotations.FieldType;
import org.springframework.data.elasticsearch.annotations.Setting;

/**
 * 全文检索统一文档（题库 + 教学资源）
 *
 * <p>字段类型选型（对应评分表「相关性排序、字段类型误设」）：
 *
 * <ul>
 *   <li>{@code title/content/answerHint}：{@code Text} + {@code cjk} 分词（中文二元分词，ES 内置无需插件）； 生产可替换为
 *       IK（ik_max_word 索引 / ik_smart 检索），避免误用 keyword 导致整句匹配不到；
 *   <li>{@code bizType/subject/stage/category}：{@code Keyword}（精确过滤/聚合，不参与相关性打分）；
 *   <li>{@code bizId/createdAtMillis/updatedAtMillis}：{@code Long}（毫秒时间戳参与排序与 search_after 游标， 避免
 *       Date 格式/时区解析歧义）。
 * </ul>
 */
@Document(indexName = "ai_trial_search", createIndex = false)
@Setting(shards = 1, replicas = 0)
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SearchDocument {

    /** 文档 id：question:1 / resource:2 */
    @Id private String id;

    /** 业务类型：QUESTION / RESOURCE（Keyword：用于精确过滤） */
    @Field(type = FieldType.Keyword)
    private String bizType;

    /** 业务主键 id */
    @Field(type = FieldType.Long)
    private Long bizId;

    /** 标题（题库取题干摘要） */
    @Field(type = FieldType.Text, analyzer = "cjk", searchAnalyzer = "cjk")
    private String title;

    /** 正文内容 */
    @Field(type = FieldType.Text, analyzer = "cjk", searchAnalyzer = "cjk")
    private String content;

    /** 答题要点 / 参考答案提示（题库） */
    @Field(type = FieldType.Text, analyzer = "cjk", searchAnalyzer = "cjk")
    private String answerHint;

    /** 学科字典码（Keyword：精确过滤） */
    @Field(type = FieldType.Keyword)
    private String subject;

    /** 学段字典码（Keyword：精确过滤） */
    @Field(type = FieldType.Keyword)
    private String stage;

    /** 细分类别：题库=question_type，资源=resource_type */
    @Field(type = FieldType.Keyword)
    private String category;

    /** 创建时间（毫秒时间戳） */
    @Field(type = FieldType.Long)
    private Long createdAtMillis;

    /** 更新时间（毫秒时间戳，默认按它倒序） */
    @Field(type = FieldType.Long)
    private Long updatedAtMillis;
}
