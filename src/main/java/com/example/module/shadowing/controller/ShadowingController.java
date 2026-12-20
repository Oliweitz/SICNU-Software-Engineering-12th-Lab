package com.example.module.shadowing.controller;

import com.example.common.BizException;
import com.example.common.PageResult;
import com.example.common.Result;
import com.example.common.ResultCode;
import com.example.module.asr.config.AsrProperties;
import com.example.module.shadowing.dto.ShadowingResultVO;
import com.example.module.shadowing.service.ShadowingService;
import com.example.security.LoginUser;
import com.example.security.UserContext;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 跟读训练接口（题目需求 7.1：入门——跟读训练、语音语调纠正）
 *
 * <ul>
 *   <li>POST /api/v1/shadowing/evaluate —— 上传 WAV + 跟读原文，返回准确度 / 音量 / 语调 / 语速分与逐句对比
 *   <li>GET /api/v1/shadowing/records —— 当前用户的跟读训练历史
 * </ul>
 *
 * <p>权限复用试讲相关权限（{@code trial:submit} / {@code trial:read}），不新增权限点。
 */
@RestController
@RequestMapping("/api/v1/shadowing")
@RequiredArgsConstructor
public class ShadowingController {

    private final ShadowingService shadowingService;

    private final AsrProperties asrProperties;

    @PostMapping(value = "/evaluate", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize(
            "hasAnyAuthority("
                    + "T(com.example.common.constants.PermissionCodes).TRIAL_SUBMIT,"
                    + "T(com.example.common.constants.PermissionCodes).TRIAL_READ)")
    public Result<ShadowingResultVO> evaluate(
            @RequestParam("file") MultipartFile file,
            @RequestParam("referenceText") String referenceText)
            throws IOException {
        if (!asrProperties.isEnabled()) {
            throw new BizException(ResultCode.NOT_FOUND, "语音识别未启用");
        }
        if (!StringUtils.hasText(asrProperties.getToken())) {
            throw new BizException(ResultCode.NOT_FOUND, "语音识别未配置 ASR_TOKEN");
        }
        if (file == null || file.isEmpty()) {
            throw new BizException(ResultCode.BAD_REQUEST, "音频文件为空");
        }
        if (file.getSize() > asrProperties.getMaxBytes()) {
            throw new BizException(
                    ResultCode.BAD_REQUEST,
                    "音频文件过大，最大 " + (asrProperties.getMaxBytes() / 1024 / 1024) + "MB");
        }
        byte[] wav = file.getBytes();
        if (!isWave(wav)) {
            throw new BizException(ResultCode.BAD_REQUEST, "仅支持 WAV 音频（16kHz/16bit/单声道）");
        }
        return Result.ok(shadowingService.evaluate(currentUser(), referenceText, wav));
    }

    @GetMapping("/records")
    @PreAuthorize(
            "hasAnyAuthority("
                    + "T(com.example.common.constants.PermissionCodes).TRIAL_SUBMIT,"
                    + "T(com.example.common.constants.PermissionCodes).TRIAL_READ)")
    public Result<PageResult<ShadowingResultVO>> records(
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "10") long pageSize) {
        if (pageNum < 1 || pageSize < 1 || pageSize > 50) {
            throw new BizException(ResultCode.BAD_REQUEST, "分页参数不合法：pageNum≥1，1≤pageSize≤50");
        }
        return Result.ok(shadowingService.records(currentUser(), pageNum, pageSize));
    }

    private LoginUser currentUser() {
        LoginUser current = UserContext.get();
        if (current == null || current.getId() == null) {
            throw new BizException(ResultCode.UNAUTHORIZED, "未登录");
        }
        return current;
    }

    private static boolean isWave(byte[] bytes) {
        return bytes.length >= 12
                && bytes[0] == 'R'
                && bytes[1] == 'I'
                && bytes[2] == 'F'
                && bytes[3] == 'F'
                && bytes[8] == 'W'
                && bytes[9] == 'A'
                && bytes[10] == 'V'
                && bytes[11] == 'E';
    }
}
