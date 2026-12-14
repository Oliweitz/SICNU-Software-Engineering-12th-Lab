package com.example.module.resource.service;

import com.example.common.PageResult;
import com.example.module.resource.dto.QuestionBankQuery;
import com.example.module.resource.dto.QuestionBankSaveRequest;
import com.example.module.resource.dto.QuestionBankVO;
import com.example.module.resource.dto.ResourceFile;
import com.example.module.resource.dto.ResourceQuery;
import com.example.module.resource.dto.ResourceSaveRequest;
import com.example.module.resource.dto.ResourceVO;
import org.springframework.web.multipart.MultipartFile;

/**
 * 题库与教学资源服务（UC-S06 / UC-A02 / UC-A03）
 *
 * <p>题库与资源为公共只读数据，任何已登录用户可查询；新建 / 修改 / 删除仅管理员 （resource:manage）。RUBRIC 评分细则模板的内容必须是通过校验的 JSON。
 */
public interface ResourceService {

    PageResult<ResourceVO> pageResources(ResourceQuery query);

    ResourceVO getResource(Long id);

    Long createResource(ResourceSaveRequest request);

    void updateResource(Long id, ResourceSaveRequest request);

    void deleteResource(Long id);

    /** 上传资源附件（覆盖原附件路径，返回更新后的资源） */
    ResourceVO uploadFile(Long id, MultipartFile file);

    /** 定位资源附件用于下载 */
    ResourceFile loadFile(Long id);

    PageResult<QuestionBankVO> pageQuestions(QuestionBankQuery query);

    QuestionBankVO getQuestion(Long id);

    Long createQuestion(QuestionBankSaveRequest request);

    void updateQuestion(Long id, QuestionBankSaveRequest request);

    void deleteQuestion(Long id);
}
