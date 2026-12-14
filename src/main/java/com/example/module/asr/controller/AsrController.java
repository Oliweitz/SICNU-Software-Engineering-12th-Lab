package com.example.module.asr.controller;

import com.example.common.BizException;
import com.example.common.Result;
import com.example.common.ResultCode;
import com.example.module.asr.client.AsrClient;
import com.example.module.asr.config.AsrProperties;
import com.example.module.asr.dto.AsrTranscriptVO;
import java.io.IOException;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 本地语音转写接口（SenseVoice sidecar）
 *
 * <p>提供独立的「WAV → 文本」能力，同时被试讲提交/评测链路（{@code AsrEvaluator}）与课堂讲解实时评测（{@code
 * LiveEvaluationService}）复用；权限复用试讲相关权限，避免新增权限点。
 */
@RestController
@RequestMapping("/api/v1/asr")
@RequiredArgsConstructor
public class AsrController {

    private static final Set<String> LANGUAGES = Set.of("auto", "zh", "en", "yue", "ja", "ko");

    private final AsrProperties properties;

    private final AsrClient asrClient;

    @PostMapping(value = "/transcribe", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize(
            "hasAnyAuthority("
                    + "T(com.example.common.constants.PermissionCodes).TRIAL_SUBMIT,"
                    + "T(com.example.common.constants.PermissionCodes).TRIAL_READ)")
    public Result<AsrTranscriptVO> transcribe(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "language", defaultValue = "zh") String language)
            throws IOException {
        if (!properties.isEnabled()) {
            throw new BizException(ResultCode.NOT_FOUND, "语音识别未启用");
        }
        if (!StringUtils.hasText(properties.getToken())) {
            // 不提供默认 Token：未注入 ASR_TOKEN 时直接拒绝，避免用开发默认值连上 sidecar（安全报告 3.12.2）
            throw new BizException(ResultCode.NOT_FOUND, "语音识别未配置 ASR_TOKEN");
        }
        if (file == null || file.isEmpty()) {
            throw new BizException(ResultCode.BAD_REQUEST, "音频文件为空");
        }
        if (file.getSize() > properties.getMaxBytes()) {
            throw new BizException(
                    ResultCode.BAD_REQUEST,
                    "音频文件过大，最大 " + (properties.getMaxBytes() / 1024 / 1024) + "MB");
        }
        if (!LANGUAGES.contains(language)) {
            throw new BizException(ResultCode.BAD_REQUEST, "不支持的语言：" + language);
        }
        byte[] wav = file.getBytes();
        if (!isWave(wav)) {
            throw new BizException(ResultCode.BAD_REQUEST, "仅支持 WAV 音频（16kHz/16bit/单声道）");
        }
        return Result.ok(asrClient.transcribe(wav, language));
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
