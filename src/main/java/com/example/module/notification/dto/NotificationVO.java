package com.example.module.notification.dto;

import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 站内通知视图 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class NotificationVO {

    private Long id;

    private String type;

    private String title;

    private String content;

    private String link;

    /** 0 未读 / 1 已读 */
    private Integer readFlag;

    private LocalDateTime createdAt;
}
