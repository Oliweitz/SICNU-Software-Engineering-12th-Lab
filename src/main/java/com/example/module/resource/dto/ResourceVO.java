package com.example.module.resource.dto;

import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 教学资源视图 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ResourceVO {

    private Long id;
    private String type;
    private String subject;
    private String title;
    private String content;
    private String filePath;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
