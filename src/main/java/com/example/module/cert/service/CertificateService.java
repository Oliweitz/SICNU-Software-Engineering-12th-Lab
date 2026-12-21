package com.example.module.cert.service;

import com.example.common.PageResult;
import com.example.module.cert.dto.CertificateVO;
import com.example.module.evaluate.DimensionScore;
import com.example.security.LoginUser;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * 达标证书服务（UC-S08）
 *
 * <p>证书在试讲评测完成后按维度分数自动判定（不再单独设置“申请”接口）：
 *
 * <ul>
 *   <li>教学表达：expression ≥ 85
 *   <li>课堂互动：interaction ≥ 85
 *   <li>课堂控场：interaction ≥ 85（控场并入课堂互动维度）
 *   <li>时间管理：time ≥ 85
 * </ul>
 *
 * <p>同一学生 + 同一任务 + 同一证书类型只颁发一次；证书文件为可打印的 HTML。
 */
public interface CertificateService {

    /** 试讲评测完成后调用：对达到阈值的维度自动颁发证书 */
    void issueIfQualified(
            Long trialId, Long studentId, Long taskId, List<DimensionScore> dimensions);

    /** 证书列表：学生本人 / 教师任务与班级 / 管理员全部 */
    PageResult<CertificateVO> pageCertificates(
            String type, Long taskId, long pageNum, long pageSize, LoginUser current);

    /** 证书详情（含权限校验） */
    CertificateVO getDetail(Long id, LoginUser current);

    /** 下载证书 HTML 文件 */
    void download(Long id, LoginUser current, HttpServletResponse response) throws IOException;

    /** 根据维度分计算达到阈值的证书类型 → 分数（供测试与颁发复用） */
    static Map<String, Double> qualifiedCertificates(List<DimensionScore> dimensions) {
        return CertificateRules.qualifiedCertificates(dimensions);
    }
}
