package com.example.module.resource.controller;

import com.example.common.BizException;
import com.example.common.PageResult;
import com.example.common.Result;
import com.example.common.ResultCode;
import com.example.common.web.MediaStreamWriter;
import com.example.module.resource.dto.ResourceFile;
import com.example.module.resource.dto.ResourceQuery;
import com.example.module.resource.dto.ResourceSaveRequest;
import com.example.module.resource.dto.ResourceVO;
import com.example.module.resource.service.ResourceService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 教学资源接口（UC-A02，见 docs/技术方案.md §7）
 *
 * <p>查询：任何已登录用户；维护（resource:manage）：管理员。 资源类型含 LESSON_PLAN / BOARD / EXAMPLE / RUBRIC 四种。 附件上传 /
 * 下载复用 {@code StorageService}，上传仅管理员（resource:manage），下载需 resource:read。
 */
@RestController
@RequestMapping("/api/v1/resources")
@RequiredArgsConstructor
public class ResourceController {

    private final ResourceService resourceService;

    private final MediaStreamWriter mediaStreamWriter;

    @GetMapping
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).RESOURCE_READ)")
    public Result<PageResult<ResourceVO>> pageResources(ResourceQuery query) {
        validatePage(query.getPageNum(), query.getPageSize());
        return Result.ok(resourceService.pageResources(query));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).RESOURCE_READ)")
    public Result<ResourceVO> getResource(@PathVariable Long id) {
        return Result.ok(resourceService.getResource(id));
    }

    @PostMapping
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).RESOURCE_MANAGE)")
    public Result<Long> create(@Valid @RequestBody ResourceSaveRequest request) {
        return Result.ok(resourceService.createResource(request));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).RESOURCE_MANAGE)")
    public Result<Void> update(
            @PathVariable Long id, @Valid @RequestBody ResourceSaveRequest request) {
        resourceService.updateResource(id, request);
        return Result.ok();
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).RESOURCE_MANAGE)")
    public Result<Void> delete(@PathVariable Long id) {
        resourceService.deleteResource(id);
        return Result.ok();
    }

    /** 上传 / 覆盖资源附件（multipart，白名单见 MediaKind.RESOURCE，≤50MB） */
    @PostMapping(value = "/{id}/file", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).RESOURCE_MANAGE)")
    public Result<ResourceVO> uploadFile(
            @PathVariable Long id, @RequestParam("file") MultipartFile file) {
        return Result.ok(resourceService.uploadFile(id, file));
    }

    /**
     * 下载资源附件（{@code attachment} 响应头，浏览器保存为文件）
     *
     * <p>同样支持 HTTP Range：断点续传依赖 206 与 {@code Content-Range}；文件名按 UTF-8 编码，中文名不再乱码。
     *
     * @param id 资源 id
     * @param request 取 Range 头与 HEAD 方法
     * @param response 由 {@link MediaStreamWriter} 直接写入
     */
    @GetMapping("/{id}/file")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).RESOURCE_READ)")
    public void downloadFile(
            @PathVariable Long id, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        ResourceFile file = resourceService.loadFile(id);
        mediaStreamWriter.write(
                request, response, file.path(), file.contentType(), file.fileName(), false);
    }

    private void validatePage(long pageNum, long pageSize) {
        if (pageNum < 1 || pageSize < 1 || pageSize > 100) {
            throw new BizException(ResultCode.BAD_REQUEST, "分页参数不合法：pageNum≥1，1≤pageSize≤100");
        }
    }
}
