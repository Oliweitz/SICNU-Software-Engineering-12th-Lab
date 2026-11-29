package com.example.module.cert.dto;

import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 达标证书视图 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CertificateVO {

    private Long id;
    private Long studentId;
    private String studentName;
    private Long taskId;
    private String taskTitle;

    /** 证书类型（字典 cert_type：EXPRESSION / INTERACTION / CONTROL / TIME） */
    private String type;

    private LocalDateTime issuedAt;
}
