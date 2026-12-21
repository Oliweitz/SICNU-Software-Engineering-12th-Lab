package com.example.module.cert.controller;

import com.example.common.BizException;
import com.example.common.PageResult;
import com.example.common.Result;
import com.example.common.ResultCode;
import com.example.module.cert.dto.CertificateVO;
import com.example.module.cert.service.CertificateService;
import com.example.security.LoginUser;
import com.example.security.UserContext;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 达标证书接口（UC-S08，见 docs/技术方案.md §7）
 *
 * <ul>
 *   <li>GET /api/v1/certs —— 证书列表（学生本人 / 教师任务与班级 / 管理员全部）
 *   <li>GET /api/v1/certs/{id} —— 证书详情
 *   <li>GET /api/v1/certs/{id}/download —— 下载可打印 HTML 证书
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/certs")
@RequiredArgsConstructor
public class CertificateController {

    private final CertificateService certificateService;

    @GetMapping
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).CERT_READ)")
    public Result<PageResult<CertificateVO>> pageCertificates(
            @RequestParam(required = false) String type,
            @RequestParam(required = false) Long taskId,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "10") long pageSize) {
        if (pageNum < 1 || pageSize < 1 || pageSize > 100) {
            throw new BizException(ResultCode.BAD_REQUEST, "分页参数不合法：pageNum≥1，1≤pageSize≤100");
        }
        return Result.ok(
                certificateService.pageCertificates(
                        type, taskId, pageNum, pageSize, currentUser()));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).CERT_READ)")
    public Result<CertificateVO> getDetail(@PathVariable Long id) {
        return Result.ok(certificateService.getDetail(id, currentUser()));
    }

    @GetMapping("/{id}/download")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).CERT_READ)")
    public void download(@PathVariable Long id, HttpServletResponse response) throws IOException {
        certificateService.download(id, currentUser(), response);
    }

    private LoginUser currentUser() {
        LoginUser current = UserContext.get();
        if (current == null || current.getId() == null) {
            throw new BizException(ResultCode.UNAUTHORIZED, "未登录");
        }
        return current;
    }
}
