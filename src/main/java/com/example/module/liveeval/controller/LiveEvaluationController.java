package com.example.module.liveeval.controller;

import com.example.common.BizException;
import com.example.common.PageResult;
import com.example.common.Result;
import com.example.common.ResultCode;
import com.example.module.asr.config.AsrProperties;
import com.example.module.evaluate.support.PoseFrame;
import com.example.module.evaluate.support.PosePoint;
import com.example.module.liveeval.dto.LiveEvalRecordVO;
import com.example.module.liveeval.dto.LivePostureRequest;
import com.example.module.liveeval.dto.LivePostureVO;
import com.example.module.liveeval.dto.LiveReportVO;
import com.example.module.liveeval.dto.LiveSessionCreateRequest;
import com.example.module.liveeval.dto.LiveSessionCreateVO;
import com.example.module.liveeval.dto.LiveTranscriptVO;
import com.example.module.liveeval.service.LiveEvalPersistenceService;
import com.example.module.liveeval.service.LiveEvaluationService;
import com.example.security.LoginUser;
import com.example.security.UserContext;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 课堂讲解实时评测接口（师范生试讲实时语音 + 姿态分析）
 *
 * <ul>
 *   <li>POST /api/v1/live-eval/sessions —— 创建评测会话（可带试讲稿用于 CER）
 *   <li>POST /api/v1/live-eval/sessions/{id}/transcribe —— 上传一个音频片段，返回转写与累计指标
 *   <li>POST /api/v1/live-eval/sessions/{id}/posture —— 上传姿态关键点帧，返回实时教姿教态指标
 *   <li>POST /api/v1/live-eval/sessions/{id}/finish —— 结束并生成汇总报告
 *   <li>GET /api/v1/live-eval/sessions/{id}/report —— 读取汇总报告
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/live-eval")
@RequiredArgsConstructor
@PreAuthorize(
        "hasAnyAuthority("
                + "T(com.example.common.constants.PermissionCodes).TRIAL_SUBMIT,"
                + "T(com.example.common.constants.PermissionCodes).TRIAL_READ)")
public class LiveEvaluationController {

    private static final Set<String> LANGUAGES = Set.of("auto", "zh", "en", "yue", "ja", "ko");

    private final LiveEvaluationService service;

    private final LiveEvalPersistenceService persistenceService;

    private final AsrProperties asrProperties;

    @PostMapping("/sessions")
    public Result<LiveSessionCreateVO> create(
            @RequestBody(required = false) LiveSessionCreateRequest request) {
        String scriptText = request == null ? null : request.getScriptText();
        Long trialId = request == null ? null : request.getTrialId();
        LoginUser current = UserContext.get();
        Long userId = current == null ? null : current.getId();
        return Result.ok(
                new LiveSessionCreateVO(service.createSession(scriptText, trialId, userId)));
    }

    /** 当前用户的实时评测历史记录 */
    @GetMapping("/records")
    public Result<PageResult<LiveEvalRecordVO>> records(
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "10") long pageSize) {
        LoginUser current = UserContext.get();
        if (current == null || current.getId() == null) {
            throw new BizException(ResultCode.UNAUTHORIZED, "未登录");
        }
        return Result.ok(persistenceService.listRecords(current.getId(), pageNum, pageSize));
    }

    @PostMapping(
            value = "/sessions/{id}/transcribe",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<LiveTranscriptVO> transcribe(
            @PathVariable Long id,
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "language", defaultValue = "zh") String language)
            throws IOException {
        validateAsrRequest(file, language);
        return Result.ok(service.transcribe(id, file.getBytes(), language));
    }

    @PostMapping("/sessions/{id}/posture")
    public Result<LivePostureVO> posture(
            @PathVariable Long id, @RequestBody LivePostureRequest request) {
        List<PoseFrame> frames = new ArrayList<>();
        if (request != null && request.getFrames() != null) {
            for (LivePostureRequest.Frame frame : request.getFrames()) {
                if (frame == null) {
                    continue;
                }
                Map<String, PosePoint> points = new LinkedHashMap<>();
                if (frame.getPoints() != null) {
                    frame.getPoints()
                            .forEach(
                                    (name, point) -> {
                                        if (name != null && point != null) {
                                            points.put(
                                                    name,
                                                    new PosePoint(
                                                            point.getX(),
                                                            point.getY(),
                                                            point.getScore()));
                                        }
                                    });
                }
                frames.add(new PoseFrame(frame.getTimestampMs(), points));
            }
        }
        return Result.ok(service.submitPosture(id, frames));
    }

    @PostMapping("/sessions/{id}/finish")
    public Result<LiveReportVO> finish(@PathVariable Long id) {
        return Result.ok(service.finish(id));
    }

    @GetMapping("/sessions/{id}/report")
    public Result<LiveReportVO> report(@PathVariable Long id) {
        return Result.ok(service.report(id));
    }

    /** 与独立 ASR 接口保持同样的入参校验口径 */
    private void validateAsrRequest(MultipartFile file, String language) {
        if (!asrProperties.isEnabled()) {
            throw new BizException(ResultCode.NOT_FOUND, "语音识别未启用");
        }
        if (!StringUtils.hasText(asrProperties.getToken())) {
            throw new BizException(ResultCode.NOT_FOUND, "语音识别未配置 ASR_TOKEN");
        }
        if (file == null || file.isEmpty()) {
            throw new BizException(ResultCode.BAD_REQUEST, "音频片段为空");
        }
        if (file.getSize() > asrProperties.getMaxBytes()) {
            throw new BizException(
                    ResultCode.BAD_REQUEST,
                    "音频片段过大，最大 " + (asrProperties.getMaxBytes() / 1024 / 1024) + "MB");
        }
        if (!LANGUAGES.contains(language)) {
            throw new BizException(ResultCode.BAD_REQUEST, "不支持的语言：" + language);
        }
        try {
            byte[] header = file.getBytes();
            boolean wave =
                    header.length >= 12
                            && header[0] == 'R'
                            && header[1] == 'I'
                            && header[2] == 'F'
                            && header[3] == 'F'
                            && header[8] == 'W'
                            && header[9] == 'A'
                            && header[10] == 'V'
                            && header[11] == 'E';
            if (!wave) {
                throw new BizException(ResultCode.BAD_REQUEST, "仅支持 WAV 音频（16kHz/16bit/单声道）");
            }
        } catch (IOException e) {
            throw new BizException(ResultCode.BAD_REQUEST, "读取音频片段失败");
        }
    }
}
