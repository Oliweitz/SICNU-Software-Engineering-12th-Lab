package com.example.module.cert.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.common.BizException;
import com.example.common.PageResult;
import com.example.common.ResultCode;
import com.example.common.enums.Role;
import com.example.common.storage.PathSecurity;
import com.example.module.cert.dto.CertificateVO;
import com.example.module.cert.entity.Certificate;
import com.example.module.cert.mapper.CertificateMapper;
import com.example.module.cert.service.CertificateRules;
import com.example.module.cert.service.CertificateService;
import com.example.module.clazz.entity.Clazz;
import com.example.module.clazz.mapper.ClazzMapper;
import com.example.module.evaluate.DimensionScore;
import com.example.module.task.entity.Task;
import com.example.module.task.mapper.TaskMapper;
import com.example.module.user.entity.SysUser;
import com.example.module.user.mapper.UserMapper;
import com.example.security.LoginUser;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.util.HtmlUtils;

/** 达标证书实现 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CertificateServiceImpl implements CertificateService {

    private static final Map<String, String> TYPE_LABELS =
            Map.of(
                    "EXPRESSION", "教学表达",
                    "INTERACTION", "课堂互动",
                    "CONTROL", "课堂控场",
                    "TIME", "时间管理");

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy年MM月dd日");

    private final CertificateMapper certificateMapper;

    private final TaskMapper taskMapper;

    private final ClazzMapper clazzMapper;

    private final UserMapper userMapper;

    @Value("${storage.local.base-dir:./uploads}")
    private String baseDir;

    @Override
    public void issueIfQualified(
            Long trialId, Long studentId, Long taskId, List<DimensionScore> dimensions) {
        Map<String, Double> qualified = CertificateRules.qualifiedCertificates(dimensions);
        if (qualified.isEmpty()) {
            return;
        }
        SysUser student = userMapper.selectById(studentId);
        Task task = taskMapper.selectById(taskId);
        if (student == null || task == null) {
            return;
        }
        for (Map.Entry<String, Double> entry : qualified.entrySet()) {
            String type = entry.getKey();
            Long exists =
                    certificateMapper.selectCount(
                            Wrappers.<Certificate>lambdaQuery()
                                    .eq(Certificate::getStudentId, studentId)
                                    .eq(Certificate::getTaskId, taskId)
                                    .eq(Certificate::getType, type));
            if (exists > 0) {
                continue;
            }
            String relativePath = null;
            try {
                relativePath = writeCertificateFile(trialId, student, task, type, entry.getValue());
            } catch (Exception e) {
                log.warn("证书文件生成失败: student={}, task={}, type={}", studentId, taskId, type, e);
            }
            if (relativePath == null) {
                continue;
            }
            Certificate certificate = new Certificate();
            certificate.setStudentId(studentId);
            certificate.setTaskId(taskId);
            certificate.setType(type);
            certificate.setFilePath(relativePath);
            certificate.setIssuedAt(LocalDateTime.now());
            try {
                certificateMapper.insert(certificate);
            } catch (DuplicateKeyException e) {
                // 并发颁发：唯一键 (student_id, task_id, type) 拦住重复插入，清理刚生成的文件
                deleteCertificateFileQuietly(relativePath);
            }
        }
    }

    private void deleteCertificateFileQuietly(String relativePath) {
        try {
            Path base = Paths.get(baseDir).toAbsolutePath().normalize();
            Path file = base.resolve(relativePath).normalize();
            if (PathSecurity.isWithin(base, file)) {
                Files.deleteIfExists(file);
            }
        } catch (Exception e) {
            log.warn("清理重复证书文件失败: path={}", relativePath, e);
        }
    }

    @Override
    public PageResult<CertificateVO> pageCertificates(
            String type, Long taskId, long pageNum, long pageSize, LoginUser current) {
        LambdaQueryWrapper<Certificate> wrapper = Wrappers.lambdaQuery();
        if (StringUtils.hasText(type)) {
            wrapper.eq(Certificate::getType, type.trim());
        }
        if (taskId != null) {
            wrapper.eq(Certificate::getTaskId, taskId);
        }
        if (isAdmin(current)) {
            // 管理员：全部证书
        } else if (isTeacher(current)) {
            List<Long> taskIds = visibleTaskIds(current.getId());
            if (taskIds.isEmpty()) {
                return new PageResult<>(0, List.of());
            }
            wrapper.in(Certificate::getTaskId, taskIds);
        } else {
            wrapper.eq(Certificate::getStudentId, current.getId());
        }
        wrapper.orderByDesc(Certificate::getIssuedAt).orderByDesc(Certificate::getId);

        Page<Certificate> page =
                certificateMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        return new PageResult<>(page.getTotal(), enrich(page.getRecords()));
    }

    @Override
    public CertificateVO getDetail(Long id, LoginUser current) {
        return enrich(List.of(findVisible(id, current))).get(0);
    }

    @Override
    public void download(Long id, LoginUser current, HttpServletResponse response)
            throws IOException {
        Certificate certificate = findVisible(id, current);
        Path base = Paths.get(baseDir).toAbsolutePath().normalize();
        Path file =
                PathSecurity.requireWithin(
                        base, base.resolve(certificate.getFilePath()), "非法的文件路径");
        if (!Files.exists(file)) {
            throw new BizException(ResultCode.NOT_FOUND, "证书文件不存在");
        }
        SysUser student = userMapper.selectById(certificate.getStudentId());
        String filename =
                StringUtils.hasText(student == null ? null : student.getRealName())
                        ? student.getRealName()
                        : "student";
        String typeLabel = TYPE_LABELS.getOrDefault(certificate.getType(), certificate.getType());
        String encoded =
                java.net.URLEncoder.encode(
                                "达标证书_" + filename + "_" + typeLabel + ".html",
                                StandardCharsets.UTF_8)
                        .replace("+", "%20");
        response.setContentType("text/html;charset=UTF-8");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setHeader("Content-Disposition", "attachment; filename*=UTF-8''" + encoded);
        Files.copy(file, response.getOutputStream());
    }

    private String writeCertificateFile(
            Long trialId, SysUser student, Task task, String type, double score)
            throws IOException {
        Path base = Paths.get(baseDir).toAbsolutePath().normalize();
        Path directory = PathSecurity.resolveWithin(base, "certs", "非法的文件路径");
        Files.createDirectories(directory);

        String fileName =
                "cert-"
                        + trialId
                        + "-"
                        + type.toLowerCase(Locale.ROOT)
                        + "-"
                        + UUID.randomUUID().toString().substring(0, 8)
                        + ".html";
        String typeLabel = TYPE_LABELS.getOrDefault(type, type);
        String studentName = HtmlUtils.htmlEscape(displayName(student));
        String taskTitle = HtmlUtils.htmlEscape(task.getTitle());
        String issued = LocalDateTime.now().format(DATE);
        String html =
                """
                <!doctype html>
                <html lang="zh-CN">
                <head>
                  <meta charset="utf-8">
                  <title>达标证书 - %s</title>
                  <style>
                    body { margin: 0; background: #eef3f8; font-family: "Microsoft YaHei", sans-serif; }
                    .cert { width: 820px; margin: 40px auto; padding: 54px 64px; background: #fff;
                            border: 10px double #14506f; text-align: center; color: #17324d; }
                    .brand { font-size: 14px; letter-spacing: 6px; color: #2fa5a5; }
                    h1 { margin: 26px 0 8px; font-size: 42px; letter-spacing: 12px; color: #14506f; }
                    h2 { margin: 0 0 30px; font-size: 20px; font-weight: 500; color: #6a8095; }
                    .name { margin: 30px 0 12px; font-size: 28px; font-weight: 700; }
                    .text { font-size: 16px; line-height: 2; color: #4a647b; }
                    .type { display: inline-block; margin: 12px 0; padding: 6px 22px; font-size: 22px;
                            color: #fff; background: linear-gradient(120deg, #14506f, #2fa5a5);
                            border-radius: 999px; }
                    .score { font-size: 18px; color: #2fa56a; font-weight: 700; }
                    .footer { display: flex; justify-content: space-between; margin-top: 54px;
                              font-size: 14px; color: #6a8095; }
                  </style>
                </head>
                <body>
                  <div class="cert">
                    <div class="brand">师范专业 AI 试讲台系统</div>
                    <h1>技能达标证书</h1>
                    <h2>TEACHING SKILL CERTIFICATE</h2>
                    <div class="name">%s</div>
                    <div class="text">在试讲任务</div>
                    <div class="text"><strong>《%s》</strong></div>
                    <div class="text">中，经 AI 多维评测达到</div>
                    <div class="type">%s</div>
                    <div class="text">维度得分 <span class="score">%.1f</span> 分，特发此证。</div>
                    <div class="footer">
                      <span>证书编号：CERT-%d-%s</span>
                      <span>颁发日期：%s</span>
                    </div>
                  </div>
                </body>
                </html>
                """
                        .formatted(
                                typeLabel,
                                studentName,
                                taskTitle,
                                typeLabel,
                                score,
                                trialId,
                                type,
                                issued);
        Path file = directory.resolve(fileName);
        Files.writeString(file, html, StandardCharsets.UTF_8);
        return "certs/" + fileName;
    }

    private List<CertificateVO> enrich(List<Certificate> certificates) {
        if (certificates.isEmpty()) {
            return List.of();
        }
        Map<Long, Task> tasks =
                taskMapper
                        .selectBatchIds(
                                certificates.stream()
                                        .map(Certificate::getTaskId)
                                        .distinct()
                                        .toList())
                        .stream()
                        .collect(Collectors.toMap(Task::getId, Function.identity()));
        Map<Long, SysUser> students =
                userMapper
                        .selectBatchIds(
                                certificates.stream()
                                        .map(Certificate::getStudentId)
                                        .distinct()
                                        .toList())
                        .stream()
                        .collect(Collectors.toMap(SysUser::getId, Function.identity()));
        return certificates.stream()
                .map(
                        certificate -> {
                            Task task = tasks.get(certificate.getTaskId());
                            SysUser student = students.get(certificate.getStudentId());
                            return CertificateVO.builder()
                                    .id(certificate.getId())
                                    .studentId(certificate.getStudentId())
                                    .studentName(displayName(student))
                                    .taskId(certificate.getTaskId())
                                    .taskTitle(task == null ? null : task.getTitle())
                                    .type(certificate.getType())
                                    .issuedAt(certificate.getIssuedAt())
                                    .build();
                        })
                .toList();
    }

    private Certificate findVisible(Long id, LoginUser current) {
        Certificate certificate = id == null ? null : certificateMapper.selectById(id);
        if (certificate == null) {
            throw new BizException(ResultCode.NOT_FOUND, "证书不存在");
        }
        Task task = taskMapper.selectById(certificate.getTaskId());
        if (isAdmin(current) || Objects.equals(certificate.getStudentId(), current.getId())) {
            return certificate;
        }
        if (isTeacher(current) && task != null) {
            Clazz clazz = clazzMapper.selectById(task.getClazzId());
            if (Objects.equals(task.getCreatedBy(), current.getId())
                    || (clazz != null && Objects.equals(clazz.getTeacherId(), current.getId()))) {
                return certificate;
            }
        }
        throw new BizException(ResultCode.FORBIDDEN, "无权查看该证书");
    }

    private List<Long> visibleTaskIds(Long teacherId) {
        List<Long> ownedClazzIds =
                clazzMapper
                        .selectList(
                                Wrappers.<Clazz>lambdaQuery().eq(Clazz::getTeacherId, teacherId))
                        .stream()
                        .map(Clazz::getId)
                        .toList();
        return taskMapper
                .selectList(
                        Wrappers.<Task>lambdaQuery()
                                .and(
                                        w -> {
                                            w.eq(Task::getCreatedBy, teacherId);
                                            if (!ownedClazzIds.isEmpty()) {
                                                w.or().in(Task::getClazzId, ownedClazzIds);
                                            }
                                        }))
                .stream()
                .map(Task::getId)
                .toList();
    }

    private String displayName(SysUser user) {
        if (user == null) {
            return "—";
        }
        return StringUtils.hasText(user.getRealName()) ? user.getRealName() : user.getUsername();
    }

    private boolean isAdmin(LoginUser current) {
        return current != null
                && current.getRoles() != null
                && current.getRoles().contains(Role.ADMIN.name());
    }

    private boolean isTeacher(LoginUser current) {
        return current != null
                && current.getRoles() != null
                && current.getRoles().contains(Role.TEACHER.name());
    }
}
