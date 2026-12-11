package com.example.module.review.controller;

import com.example.common.BizException;
import com.example.common.PageResult;
import com.example.common.Result;
import com.example.common.ResultCode;
import com.example.module.review.dto.ReviewAudioFile;
import com.example.module.review.dto.ReviewCreateRequest;
import com.example.module.review.dto.ReviewQuery;
import com.example.module.review.dto.ReviewVO;
import com.example.module.review.service.ReviewService;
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
 * 教师批阅接口（UC-T03，见 docs/技术方案.md §7）
 *
 * <ul>
 *   <li>POST /api/v1/reviews —— 教师 / 管理员提交评分与文字点评（review:manage）
 *   <li>GET /api/v1/reviews —— 批阅列表（学生看自己的、教师看自己任务/班级、管理员全部）
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/reviews")
@RequiredArgsConstructor
public class ReviewController {

    private final ReviewService reviewService;

    @PostMapping
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).REVIEW_MANAGE)")
    public Result<ReviewVO> create(@Valid @RequestBody ReviewCreateRequest request) {
        return Result.ok(reviewService.create(request, currentUser()));
    }

    @GetMapping
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).TRIAL_READ)")
    public Result<PageResult<ReviewVO>> page(ReviewQuery query) {
        if (query.getPageNum() < 1 || query.getPageSize() < 1 || query.getPageSize() > 100) {
            throw new BizException(ResultCode.BAD_REQUEST, "分页参数不合法：pageNum≥1，1≤pageSize≤100");
        }
        return Result.ok(reviewService.page(query, currentUser()));
    }

    /**
     * 上传 / 覆盖语音点评（multipart，字段名 {@code file}）
     *
     * <p>对应题目需求 8.3「文字 / 语音点评」：与文字点评并存，仅该批阅的教师可上传。
     */
    @PostMapping(value = "/{id}/audio", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).REVIEW_MANAGE)")
    public Result<ReviewVO> uploadAudio(
            @PathVariable Long id, @RequestParam("file") MultipartFile file) {
        return Result.ok(reviewService.uploadAudio(id, file, currentUser()));
    }

    /**
     * 播放语音点评
     *
     * <p>需要 {@code Authorization} 头，前端用 axios 取 blob 后播放；按试讲可见性校验权限。
     */
    @GetMapping("/{id}/audio")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).TRIAL_READ)")
    public ResponseEntity<Resource> audio(@PathVariable Long id) throws IOException {
        ReviewAudioFile audio = reviewService.loadAudio(id, currentUser());
        Resource resource = new FileSystemResource(audio.path());
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(audio.contentType()))
                .contentLength(Files.size(audio.path()))
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        "inline; filename=\"" + audio.fileName() + "\"")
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
