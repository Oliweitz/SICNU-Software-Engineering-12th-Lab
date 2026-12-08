package com.example.module.trial.controller;

import com.example.common.BizException;
import com.example.common.PageResult;
import com.example.common.Result;
import com.example.common.ResultCode;
import com.example.module.trial.dto.ReportVO;
import com.example.module.trial.dto.TrialDetailVO;
import com.example.module.trial.dto.TrialSubmitRequest;
import com.example.module.trial.dto.TrialVO;
import com.example.module.trial.service.TrialService;
import com.example.security.LoginUser;
import com.example.security.UserContext;
import jakarta.validation.Valid;
import java.io.IOException;
import java.nio.file.Files;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 试讲接口（UC-S04 提交试讲 / UC-S05 查看报告，见 docs/技术方案.md §7）
 *
 * <ul>
 *   <li>POST /api/v1/trials —— 提交试讲，同一请求内完成评测并返回报告
 *   <li>POST /api/v1/trials/{id}/media —— 上传试讲音视频；WAV 音频会同步 ASR 并重新评测
 *   <li>GET /api/v1/trials/{id}/media/{kind} —— 回放音视频（需试讲可见权限）
 *   <li>GET /api/v1/trials —— 试讲列表（按角色裁剪）
 *   <li>GET /api/v1/trials/{id} —— 试讲详情 + 报告
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/trials")
@RequiredArgsConstructor
public class TrialController {

    private final TrialService trialService;

    @PostMapping
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).TRIAL_SUBMIT)")
    public Result<ReportVO> submit(@Valid @RequestBody TrialSubmitRequest request) {
        return Result.ok(trialService.submit(request, currentUser()));
    }

    @GetMapping
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).TRIAL_READ)")
    public Result<PageResult<TrialVO>> page(
            @RequestParam(required = false) Long taskId,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "10") long pageSize) {
        if (pageNum < 1 || pageSize < 1 || pageSize > 100) {
            throw new BizException(ResultCode.BAD_REQUEST, "分页参数不合法：pageNum≥1，1≤pageSize≤100");
        }
        return Result.ok(trialService.page(taskId, status, pageNum, pageSize, currentUser()));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).TRIAL_READ)")
    public Result<TrialDetailVO> detail(@PathVariable Long id) {
        return Result.ok(trialService.detail(id, currentUser()));
    }

    /** 上传试讲音视频（音频若为 WAV 会同步转写并重新评测） */
    @PostMapping(value = "/{id}/media", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).TRIAL_SUBMIT)")
    public Result<ReportVO> uploadMedia(
            @PathVariable Long id,
            @RequestParam("kind") String kind,
            @RequestParam("file") MultipartFile file) {
        return Result.ok(trialService.uploadMedia(id, kind, file, currentUser()));
    }

    /** 音视频回放：返回文件流，前端以 blob 方式携带 JWT 拉取 */
    @GetMapping("/{id}/media/{kind}")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).TRIAL_READ)")
    public ResponseEntity<Resource> media(@PathVariable Long id, @PathVariable String kind)
            throws IOException {
        TrialService.MediaFile media = trialService.loadMedia(id, kind, currentUser());
        FileSystemResource resource = new FileSystemResource(media.path());
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(media.contentType()))
                .contentLength(Files.size(media.path()))
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline")
                .body(resource);
    }

    private LoginUser currentUser() {
        LoginUser current = UserContext.get();
        if (current == null || current.getId() == null) {
            throw new BizException(ResultCode.UNAUTHORIZED, "未登录");
        }
        return current;
    }
}
