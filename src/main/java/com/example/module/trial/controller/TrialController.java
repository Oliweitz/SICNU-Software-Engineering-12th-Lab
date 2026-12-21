package com.example.module.trial.controller;

import com.example.common.BizException;
import com.example.common.PageResult;
import com.example.common.Result;
import com.example.common.ResultCode;
import com.example.common.web.MediaStreamWriter;
import com.example.module.trial.dto.PostureFramesRequest;
import com.example.module.trial.dto.ReportVO;
import com.example.module.trial.dto.TrialDetailVO;
import com.example.module.trial.dto.TrialMediaFile;
import com.example.module.trial.dto.TrialMediaVO;
import com.example.module.trial.dto.TrialSubmitRequest;
import com.example.module.trial.dto.TrialVO;
import com.example.module.trial.service.TrialService;
import com.example.security.LoginUser;
import com.example.security.UserContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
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
 *   <li>GET /api/v1/trials —— 试讲列表（按角色裁剪）
 *   <li>GET /api/v1/trials/{id} —— 试讲详情 + 报告
 *   <li>POST /api/v1/trials/{id}/media —— 上传试讲音视频
 *   <li>GET /api/v1/trials/{id}/media/{kind} —— 播放 / 下载试讲音视频
 *   <li>POST /api/v1/trials/{id}/re-evaluate —— 视频、板书等同步重评测（ASR 走独立异步任务）
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/trials")
@RequiredArgsConstructor
public class TrialController {

    private final TrialService trialService;

    private final MediaStreamWriter mediaStreamWriter;

    @PostMapping
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).TRIAL_SUBMIT)")
    public Result<ReportVO> submit(@Valid @RequestBody TrialSubmitRequest request) {
        return Result.ok(trialService.submit(request, currentUser()));
    }

    @GetMapping
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).TRIAL_READ)")
    public Result<PageResult<TrialVO>> pageTrials(
            @RequestParam(required = false) Long taskId,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "10") long pageSize) {
        if (pageNum < 1 || pageSize < 1 || pageSize > 100) {
            throw new BizException(ResultCode.BAD_REQUEST, "分页参数不合法：pageNum≥1，1≤pageSize≤100");
        }
        return Result.ok(trialService.pageTrials(taskId, status, pageNum, pageSize, currentUser()));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).TRIAL_READ)")
    public Result<TrialDetailVO> getDetail(@PathVariable Long id) {
        return Result.ok(trialService.getDetail(id, currentUser()));
    }

    /**
     * 上传试讲音视频（multipart）
     *
     * @param id 试讲 id
     * @param kind audio / video
     * @param file 上传文件
     */
    @PostMapping(value = "/{id}/media", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).TRIAL_SUBMIT)")
    public Result<TrialMediaVO> uploadMedia(
            @PathVariable Long id,
            @RequestParam("kind") String kind,
            @RequestParam("file") MultipartFile file) {
        return Result.ok(trialService.uploadMedia(id, kind, file, currentUser()));
    }

    /**
     * 播放 / 下载试讲音视频
     *
     * <p>响应带 {@code Content-Disposition: inline}，浏览器可用 blob 播放；需要 {@code Authorization} 头， 故前端用
     * axios 取回 blob 后再播放，不能把该 URL 直接写进 {@code <video src>}。
     *
     * <p>支持 HTTP Range（RFC 7233）：206 支持拖动进度条，Range 越界回 416，无 Range 时回 200 全量。
     *
     * @param id 试讲 id
     * @param kind audio / video
     * @param request 取 Range 头与 HEAD 方法
     * @param response 由 {@link MediaStreamWriter} 直接写入
     */
    @GetMapping("/{id}/media/{kind}")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).TRIAL_READ)")
    public void downloadMedia(
            @PathVariable Long id,
            @PathVariable String kind,
            HttpServletRequest request,
            HttpServletResponse response)
            throws IOException {
        TrialMediaFile media = trialService.loadMedia(id, kind, currentUser());
        mediaStreamWriter.write(
                request, response, media.path(), media.contentType(), media.fileName(), true);
    }

    /** 同步重评测视频、板书和已有 ASR 文本；不在请求线程内执行语音转写。 */
    @PostMapping("/{id}/re-evaluate")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).TRIAL_SUBMIT)")
    public Result<ReportVO> reEvaluate(@PathVariable Long id) {
        return Result.ok(trialService.reEvaluate(id, currentUser()));
    }

    /**
     * 保存浏览器端视频姿态关键点帧并重新评测（教姿教态客观分析，需求 4.3）
     *
     * <p>前端用 MediaPipe Pose 分析已上传视频后上报帧序列；后端落库 trial.pose_frames_json 并重评测。
     */
    @PostMapping("/{id}/posture-frames")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).TRIAL_SUBMIT)")
    public Result<ReportVO> submitPostureFrames(
            @PathVariable Long id, @RequestBody PostureFramesRequest request) {
        return Result.ok(trialService.submitPostureFrames(id, request, currentUser()));
    }

    private LoginUser currentUser() {
        LoginUser current = UserContext.get();
        if (current == null || current.getId() == null) {
            throw new BizException(ResultCode.UNAUTHORIZED, "未登录");
        }
        return current;
    }
}
