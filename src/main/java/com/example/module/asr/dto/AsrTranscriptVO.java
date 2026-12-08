package com.example.module.asr.dto;

/** 语音转写结果 */
public record AsrTranscriptVO(
        String text, double audioSeconds, double inferenceSeconds, String language) {}
