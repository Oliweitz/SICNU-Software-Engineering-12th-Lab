package com.example.module.dict.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.example.common.BizException;
import com.example.common.ResultCode;
import com.example.common.cache.HotDataCache;
import com.example.module.dict.dto.DictItemAdminVO;
import com.example.module.dict.dto.DictItemSaveRequest;
import com.example.module.dict.dto.DictItemVO;
import com.example.module.dict.dto.DictTypeSaveRequest;
import com.example.module.dict.dto.DictTypeVO;
import com.example.module.dict.entity.SysDictItem;
import com.example.module.dict.entity.SysDictType;
import com.example.module.dict.mapper.SysDictItemMapper;
import com.example.module.dict.mapper.SysDictTypeMapper;
import com.example.module.dict.service.DictService;
import java.util.List;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import tools.jackson.core.type.TypeReference;

/** 数据字典实现（静态热点：类型/字典项读取走 {@link HotDataCache}，写操作在事务提交后失效缓存） */
@Service
@RequiredArgsConstructor
public class DictServiceImpl implements DictService {

    /** 字典类型列表缓存键（静态热点） */
    static final String CACHE_TYPES = "cache:dict:types";

    /** 某字典启用项列表缓存键前缀（静态热点） */
    static final String CACHE_ITEMS_PREFIX = "cache:dict:items:";

    private final SysDictTypeMapper dictTypeMapper;

    private final SysDictItemMapper dictItemMapper;

    private final HotDataCache cache;

    @Override
    public List<DictTypeVO> listTypes() {
        return cache.getOrLoadStatic(
                CACHE_TYPES,
                new TypeReference<List<DictTypeVO>>() {},
                () ->
                        dictTypeMapper
                                .selectList(
                                        Wrappers.<SysDictType>lambdaQuery()
                                                .orderByAsc(SysDictType::getDictType))
                                .stream()
                                .map(
                                        type ->
                                                DictTypeVO.builder()
                                                        .dictType(type.getDictType())
                                                        .dictName(type.getDictName())
                                                        .remark(type.getRemark())
                                                        .build())
                                .toList());
    }

    @Override
    public List<DictItemVO> listItems(String dictType) {
        if (!StringUtils.hasText(dictType)) {
            return List.of();
        }
        String normalized = dictType.trim();
        return cache.getOrLoadStatic(
                itemsKey(normalized),
                new TypeReference<List<DictItemVO>>() {},
                () ->
                        dictItemMapper
                                .selectList(
                                        Wrappers.<SysDictItem>lambdaQuery()
                                                .eq(SysDictItem::getDictType, normalized)
                                                .eq(SysDictItem::getEnabled, 1)
                                                .orderByAsc(SysDictItem::getSortNo)
                                                .orderByAsc(SysDictItem::getId))
                                .stream()
                                .map(
                                        item ->
                                                DictItemVO.builder()
                                                        .value(item.getItemValue())
                                                        .label(item.getItemLabel())
                                                        .sortNo(item.getSortNo())
                                                        .build())
                                .toList());
    }

    private static String itemsKey(String dictType) {
        return CACHE_ITEMS_PREFIX + dictType;
    }

    @Override
    public List<DictItemAdminVO> listItemsForAdmin(String dictType) {
        SysDictType type = requireType(dictType);
        return dictItemMapper
                .selectList(
                        Wrappers.<SysDictItem>lambdaQuery()
                                .eq(SysDictItem::getDictType, type.getDictType())
                                .orderByAsc(SysDictItem::getSortNo)
                                .orderByAsc(SysDictItem::getId))
                .stream()
                .map(
                        item ->
                                DictItemAdminVO.builder()
                                        .id(item.getId())
                                        .value(item.getItemValue())
                                        .label(item.getItemLabel())
                                        .sortNo(item.getSortNo())
                                        .enabled(item.getEnabled())
                                        .build())
                .toList();
    }

    @Override
    public void createType(DictTypeSaveRequest request) {
        String dictType = request.getDictType().trim();
        SysDictType type = new SysDictType();
        type.setDictType(dictType);
        type.setDictName(request.getDictName().trim());
        type.setRemark(normalize(request.getRemark()));
        try {
            dictTypeMapper.insert(type);
        } catch (DuplicateKeyException e) {
            // 唯一键包含逻辑删除行：历史删除记录仍占用编码，故提示「含已删除记录」
            throw new BizException(ResultCode.BAD_REQUEST, "字典类型已存在（含已删除记录）：" + dictType);
        }
        cache.evictAfterCommit(CACHE_TYPES);
    }

    @Override
    public void updateType(String dictType, DictTypeSaveRequest request) {
        String pathType = dictType == null ? "" : dictType.trim();
        String bodyType = request.getDictType() == null ? null : request.getDictType().trim();
        if (!Objects.equals(pathType, bodyType)) {
            throw new BizException(ResultCode.BAD_REQUEST, "请求体字典类型与路径不一致：" + bodyType);
        }
        SysDictType type = requireType(pathType);
        dictTypeMapper.update(
                null,
                Wrappers.<SysDictType>lambdaUpdate()
                        .eq(SysDictType::getId, type.getId())
                        .set(SysDictType::getDictName, request.getDictName().trim())
                        .set(SysDictType::getRemark, normalize(request.getRemark())));
        cache.evictAfterCommit(CACHE_TYPES);
    }

    @Override
    @Transactional
    public void deleteType(String dictType) {
        SysDictType type = requireType(dictType);
        dictTypeMapper.delete(
                Wrappers.<SysDictType>lambdaQuery()
                        .eq(SysDictType::getDictType, type.getDictType()));
        dictItemMapper.delete(
                Wrappers.<SysDictItem>lambdaQuery()
                        .eq(SysDictItem::getDictType, type.getDictType()));
        cache.evictAfterCommit(CACHE_TYPES, itemsKey(type.getDictType()));
    }

    @Override
    public void createItem(String dictType, DictItemSaveRequest request) {
        SysDictType type = requireType(dictType);
        SysDictItem item = new SysDictItem();
        item.setDictType(type.getDictType());
        item.setItemValue(request.getItemValue().trim());
        item.setItemLabel(request.getItemLabel().trim());
        item.setSortNo(normalizeSortNo(request.getSortNo()));
        item.setEnabled(normalizeEnabled(request.getEnabled()));
        try {
            dictItemMapper.insert(item);
        } catch (DuplicateKeyException e) {
            throw new BizException(ResultCode.BAD_REQUEST, "字典项已存在（含已删除记录）：" + item.getItemValue());
        }
        cache.evictAfterCommit(itemsKey(type.getDictType()));
    }

    @Override
    public void updateItem(String dictType, String itemValue, DictItemSaveRequest request) {
        SysDictItem item = requireItem(dictType, itemValue);
        dictItemMapper.update(
                null,
                Wrappers.<SysDictItem>lambdaUpdate()
                        .eq(SysDictItem::getId, item.getId())
                        .set(SysDictItem::getItemLabel, request.getItemLabel().trim())
                        .set(SysDictItem::getSortNo, normalizeSortNo(request.getSortNo()))
                        .set(SysDictItem::getEnabled, normalizeEnabled(request.getEnabled())));
        cache.evictAfterCommit(itemsKey(item.getDictType()));
    }

    @Override
    public void deleteItem(String dictType, String itemValue) {
        SysDictItem item = requireItem(dictType, itemValue);
        dictItemMapper.deleteById(item.getId());
        cache.evictAfterCommit(itemsKey(item.getDictType()));
    }

    /** 按编码定位字典类型，不存在抛 404 */
    private SysDictType requireType(String dictType) {
        String value = dictType == null ? null : dictType.trim();
        SysDictType type =
                StringUtils.hasText(value)
                        ? dictTypeMapper.selectOne(
                                Wrappers.<SysDictType>lambdaQuery()
                                        .eq(SysDictType::getDictType, value))
                        : null;
        if (type == null) {
            throw new BizException(ResultCode.NOT_FOUND, "字典类型不存在：" + dictType);
        }
        return type;
    }

    /** 按「类型 + 字典码」定位字典项，不存在抛 404 */
    private SysDictItem requireItem(String dictType, String itemValue) {
        String type = dictType == null ? null : dictType.trim();
        String value = itemValue == null ? null : itemValue.trim();
        SysDictItem item =
                StringUtils.hasText(type) && StringUtils.hasText(value)
                        ? dictItemMapper.selectOne(
                                Wrappers.<SysDictItem>lambdaQuery()
                                        .eq(SysDictItem::getDictType, type)
                                        .eq(SysDictItem::getItemValue, value))
                        : null;
        if (item == null) {
            throw new BizException(ResultCode.NOT_FOUND, "字典项不存在：" + itemValue);
        }
        return item;
    }

    private String normalize(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    private Integer normalizeSortNo(Integer sortNo) {
        return sortNo == null ? 0 : sortNo;
    }

    /** 启用状态只允许 0 / 1，未传按启用处理 */
    private Integer normalizeEnabled(Integer enabled) {
        if (enabled == null) {
            return 1;
        }
        if (enabled != 0 && enabled != 1) {
            throw new BizException(ResultCode.BAD_REQUEST, "启用状态只能是 0 或 1");
        }
        return enabled;
    }
}
