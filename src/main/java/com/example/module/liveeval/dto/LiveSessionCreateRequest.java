package com.example.module.liveeval.dto;

import lombok.Data;

/** 创建课堂讲解评测会话请求：试讲稿可选（填写后用于字错率 CER 对比） */
@Data
public class LiveSessionCreateRequest {

    private String scriptText;

    /** 可选：关联的试讲 id（虚拟课堂讲解评测时传入，评测结束会写回正式报告） */
    private Long trialId;
}
