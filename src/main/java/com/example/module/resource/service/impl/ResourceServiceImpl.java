package com.example.module.resource.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.common.BizException;
import com.example.common.PageResult;
import com.example.common.ResultCode;
import com.example.common.cache.HotDataCache;
import com.example.common.storage.MediaKind;
import com.example.common.storage.StorageService;
import com.example.common.storage.StoredFile;
import com.example.module.dict.dto.DictItemVO;
import com.example.module.dict.service.DictService;
import com.example.module.evaluate.RubricValidator;
import com.example.module.resource.dto.QuestionBankQuery;
import com.example.module.resource.dto.QuestionBankSaveRequest;
import com.example.module.resource.dto.QuestionBankVO;
import com.example.module.resource.dto.ResourceFile;
import com.example.module.resource.dto.ResourceQuery;
import com.example.module.resource.dto.ResourceSaveRequest;
import com.example.module.resource.dto.ResourceVO;
import com.example.module.resource.entity.QuestionBank;
import com.example.module.resource.entity.Resource;
import com.example.module.resource.mapper.QuestionBankMapper;
import com.example.module.resource.mapper.ResourceMapper;
import com.example.module.resource.service.ResourceService;
import com.example.module.search.document.SearchBizType;
import com.example.module.search.event.ResourceSearchEvent;
import java.nio.file.Path;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** 题库与教学资源实现（题库/资源分页查询走查询热点缓存，写操作通过版本号失效） */
@Service
@RequiredArgsConstructor
public class ResourceServiceImpl implements ResourceService {

    private static final String RUBRIC = "RUBRIC";

    private static final String RESOURCE_FILE_CATEGORY = "resource-files";

    private static final String RESOURCE_CACHE_VERSION = "cache:resource:version";

    private static final String QUESTION_CACHE_VERSION = "cache:qbank:version";

    private static final TypeReference<PageResult<ResourceVO>> RESOURCE_PAGE_TYPE =
            new TypeReference<>() {};

    private static final TypeReference<PageResult<QuestionBankVO>> QUESTION_PAGE_TYPE =
            new TypeReference<>() {};

    private final ResourceMapper resourceMapper;

    private final QuestionBankMapper questionBankMapper;

    private final DictService dictService;

    private final ObjectMapper objectMapper;

    private final StorageService storageService;

    private final HotDataCache hotDataCache;

    private final ApplicationEventPublisher eventPublisher;

    private void publishSearchEvent(SearchBizType type, Long id, boolean deleted) {
        eventPublisher.publishEvent(new ResourceSearchEvent(type, id, deleted));
    }

    @Override
    public PageResult<ResourceVO> pageResources(ResourceQuery query) {
        long version = hotDataCache.version(RESOURCE_CACHE_VERSION);
        return hotDataCache.getOrLoadQuery(
                resourceCacheKey(query, version),
                RESOURCE_PAGE_TYPE,
                page -> page.getRecords() == null || page.getRecords().isEmpty(),
                () -> queryResources(query));
    }

    private PageResult<ResourceVO> queryResources(ResourceQuery query) {
        LambdaQueryWrapper<Resource> wrapper = Wrappers.lambdaQuery();
        if (StringUtils.hasText(query.getType())) {
            wrapper.eq(Resource::getType, query.getType().trim());
        }
        if (StringUtils.hasText(query.getSubject())) {
            wrapper.eq(Resource::getSubject, query.getSubject().trim());
        }
        if (StringUtils.hasText(query.getKeyword())) {
            String keyword = query.getKeyword().trim();
            wrapper.and(
                    w ->
                            w.like(Resource::getTitle, keyword)
                                    .or()
                                    .like(Resource::getContent, keyword));
        }
        wrapper.orderByDesc(Resource::getId);
        Page<Resource> page =
                resourceMapper.selectPage(
                        new Page<>(query.getPageNum(), query.getPageSize()), wrapper);
        return new PageResult<>(
                page.getTotal(), page.getRecords().stream().map(this::toVo).toList());
    }

    private static String resourceCacheKey(ResourceQuery query, long version) {
        return "cache:resource:page:"
                + version
                + ":"
                + norm(query.getType())
                + ":"
                + norm(query.getSubject())
                + ":"
                + norm(query.getKeyword())
                + ":"
                + query.getPageNum()
                + ":"
                + query.getPageSize();
    }

    private static String norm(String value) {
        return value == null ? "" : value.trim();
    }

    @Override
    public ResourceVO getResource(Long id) {
        return toVo(findResource(id));
    }

    @Override
    @Transactional
    public Long createResource(ResourceSaveRequest request) {
        validateResource(request);
        Resource resource = new Resource();
        applyResource(resource, request);
        resourceMapper.insert(resource);
        hotDataCache.bumpVersionAfterCommit(RESOURCE_CACHE_VERSION);
        publishSearchEvent(SearchBizType.RESOURCE, resource.getId(), false);
        return resource.getId();
    }

    @Override
    @Transactional
    public void updateResource(Long id, ResourceSaveRequest request) {
        Resource resource = findResource(id);
        validateResource(request);
        applyResource(resource, request);
        resourceMapper.updateById(resource);
        hotDataCache.bumpVersionAfterCommit(RESOURCE_CACHE_VERSION);
        publishSearchEvent(SearchBizType.RESOURCE, resource.getId(), false);
    }

    @Override
    @Transactional
    public void deleteResource(Long id) {
        findResource(id);
        resourceMapper.deleteById(id);
        hotDataCache.bumpVersionAfterCommit(RESOURCE_CACHE_VERSION);
        publishSearchEvent(SearchBizType.RESOURCE, id, true);
    }

    @Override
    @Transactional
    public ResourceVO uploadFile(Long id, MultipartFile file) {
        Resource resource = findResource(id);
        StoredFile stored = storageService.store(MediaKind.RESOURCE, RESOURCE_FILE_CATEGORY, file);
        String previous = resource.getFilePath();
        resource.setFilePath(stored.relativePath());
        resourceMapper.updateById(resource);
        hotDataCache.bumpVersionAfterCommit(RESOURCE_CACHE_VERSION);
        publishSearchEvent(SearchBizType.RESOURCE, resource.getId(), false);
        // 仅清理本接口上传的旧附件，不触碰管理员手工填写的路径
        if (StringUtils.hasText(previous)
                && previous.startsWith(RESOURCE_FILE_CATEGORY + "/")
                && !previous.equals(stored.relativePath())) {
            try {
                storageService.delete(previous);
            } catch (Exception e) {
                // 旧附件清理失败不影响新附件生效
            }
        }
        return toVo(resource);
    }

    @Override
    public ResourceFile loadFile(Long id) {
        Resource resource = findResource(id);
        String filePath = resource.getFilePath();
        if (!StringUtils.hasText(filePath)) {
            throw new BizException(ResultCode.NOT_FOUND, "该资源没有上传附件");
        }
        Path path = storageService.locate(filePath);
        String extension = "";
        int dot = filePath.lastIndexOf('.');
        if (dot >= 0) {
            extension = filePath.substring(dot);
        }
        String fileName = "resource-" + resource.getId() + extension;
        String contentType =
                MediaTypeFactory.getMediaType(fileName)
                        .map(MediaType::toString)
                        .orElse(MediaType.APPLICATION_OCTET_STREAM_VALUE);
        return new ResourceFile(path, contentType, fileName);
    }

    @Override
    public PageResult<QuestionBankVO> pageQuestions(QuestionBankQuery query) {
        long version = hotDataCache.version(QUESTION_CACHE_VERSION);
        return hotDataCache.getOrLoadQuery(
                questionCacheKey(query, version),
                QUESTION_PAGE_TYPE,
                page -> page.getRecords() == null || page.getRecords().isEmpty(),
                () -> queryQuestions(query));
    }

    private PageResult<QuestionBankVO> queryQuestions(QuestionBankQuery query) {
        LambdaQueryWrapper<QuestionBank> wrapper = Wrappers.lambdaQuery();
        if (StringUtils.hasText(query.getSubject())) {
            wrapper.eq(QuestionBank::getSubject, query.getSubject().trim());
        }
        if (StringUtils.hasText(query.getStage())) {
            wrapper.eq(QuestionBank::getStage, query.getStage().trim());
        }
        if (StringUtils.hasText(query.getType())) {
            wrapper.eq(QuestionBank::getType, query.getType().trim());
        }
        if (StringUtils.hasText(query.getKeyword())) {
            String keyword = query.getKeyword().trim();
            wrapper.and(
                    w ->
                            w.like(QuestionBank::getContent, keyword)
                                    .or()
                                    .like(QuestionBank::getAnswerHint, keyword));
        }
        wrapper.orderByDesc(QuestionBank::getId);
        Page<QuestionBank> page =
                questionBankMapper.selectPage(
                        new Page<>(query.getPageNum(), query.getPageSize()), wrapper);
        return new PageResult<>(
                page.getTotal(), page.getRecords().stream().map(this::toVo).toList());
    }

    private static String questionCacheKey(QuestionBankQuery query, long version) {
        return "cache:qbank:page:"
                + version
                + ":"
                + norm(query.getSubject())
                + ":"
                + norm(query.getStage())
                + ":"
                + norm(query.getType())
                + ":"
                + norm(query.getKeyword())
                + ":"
                + query.getPageNum()
                + ":"
                + query.getPageSize();
    }

    @Override
    public QuestionBankVO getQuestion(Long id) {
        return toVo(findQuestion(id));
    }

    @Override
    @Transactional
    public Long createQuestion(QuestionBankSaveRequest request) {
        validateQuestion(request);
        QuestionBank question = new QuestionBank();
        applyQuestion(question, request);
        questionBankMapper.insert(question);
        hotDataCache.bumpVersionAfterCommit(QUESTION_CACHE_VERSION);
        publishSearchEvent(SearchBizType.QUESTION, question.getId(), false);
        return question.getId();
    }

    @Override
    @Transactional
    public void updateQuestion(Long id, QuestionBankSaveRequest request) {
        QuestionBank question = findQuestion(id);
        validateQuestion(request);
        applyQuestion(question, request);
        questionBankMapper.updateById(question);
        hotDataCache.bumpVersionAfterCommit(QUESTION_CACHE_VERSION);
        publishSearchEvent(SearchBizType.QUESTION, question.getId(), false);
    }

    @Override
    @Transactional
    public void deleteQuestion(Long id) {
        findQuestion(id);
        questionBankMapper.deleteById(id);
        hotDataCache.bumpVersionAfterCommit(QUESTION_CACHE_VERSION);
        publishSearchEvent(SearchBizType.QUESTION, id, true);
    }

    private void validateResource(ResourceSaveRequest request) {
        validateDict("resource_type", request.getType(), "资源类型");
        validateDict("subject", request.getSubject(), "学科");
        if (RUBRIC.equals(request.getType())) {
            validateRubricJson(request.getContent());
        }
    }

    private void validateQuestion(QuestionBankSaveRequest request) {
        validateDict("subject", request.getSubject(), "学科");
        validateDict("stage", request.getStage(), "学段");
        validateDict("question_type", request.getType(), "题目类型");
    }

    private void validateRubricJson(String content) {
        if (!StringUtils.hasText(content)) {
            throw new BizException(ResultCode.BAD_REQUEST, "评分细则模板必须填写 JSON 内容");
        }
        try {
            JsonNode root = objectMapper.readTree(content);
            RubricValidator.validate(root);
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException(ResultCode.BAD_REQUEST, "评分细则不是合法 JSON");
        }
    }

    private void validateDict(String dictType, String value, String label) {
        List<DictItemVO> items = dictService.listItems(dictType);
        boolean valid = items.stream().anyMatch(item -> item.getValue().equals(value.trim()));
        if (!valid) {
            throw new BizException(ResultCode.BAD_REQUEST, label + "取值不合法：" + value);
        }
    }

    private void applyResource(Resource resource, ResourceSaveRequest request) {
        resource.setType(request.getType().trim());
        resource.setSubject(request.getSubject().trim());
        resource.setTitle(request.getTitle().trim());
        resource.setContent(
                StringUtils.hasText(request.getContent()) ? request.getContent() : null);
        resource.setFilePath(
                StringUtils.hasText(request.getFilePath()) ? request.getFilePath().trim() : null);
    }

    private void applyQuestion(QuestionBank question, QuestionBankSaveRequest request) {
        question.setSubject(request.getSubject().trim());
        question.setStage(request.getStage().trim());
        question.setType(request.getType().trim());
        question.setContent(request.getContent().trim());
        question.setAnswerHint(
                StringUtils.hasText(request.getAnswerHint())
                        ? request.getAnswerHint().trim()
                        : null);
    }

    private Resource findResource(Long id) {
        Resource resource = id == null ? null : resourceMapper.selectById(id);
        if (resource == null) {
            throw new BizException(ResultCode.NOT_FOUND, "资源不存在");
        }
        return resource;
    }

    private QuestionBank findQuestion(Long id) {
        QuestionBank question = id == null ? null : questionBankMapper.selectById(id);
        if (question == null) {
            throw new BizException(ResultCode.NOT_FOUND, "题目不存在");
        }
        return question;
    }

    private ResourceVO toVo(Resource resource) {
        return ResourceVO.builder()
                .id(resource.getId())
                .type(resource.getType())
                .subject(resource.getSubject())
                .title(resource.getTitle())
                .content(resource.getContent())
                .filePath(resource.getFilePath())
                .createdAt(resource.getCreatedAt())
                .updatedAt(resource.getUpdatedAt())
                .build();
    }

    private QuestionBankVO toVo(QuestionBank question) {
        return QuestionBankVO.builder()
                .id(question.getId())
                .subject(question.getSubject())
                .stage(question.getStage())
                .type(question.getType())
                .content(question.getContent())
                .answerHint(question.getAnswerHint())
                .createdAt(question.getCreatedAt())
                .build();
    }
}
