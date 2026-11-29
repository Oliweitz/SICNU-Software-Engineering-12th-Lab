package com.example.module.dict.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.example.module.dict.dto.DictItemVO;
import com.example.module.dict.dto.DictTypeVO;
import com.example.module.dict.entity.SysDictItem;
import com.example.module.dict.entity.SysDictType;
import com.example.module.dict.mapper.SysDictItemMapper;
import com.example.module.dict.mapper.SysDictTypeMapper;
import com.example.module.dict.service.DictService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/** 数据字典只读实现 */
@Service
@RequiredArgsConstructor
public class DictServiceImpl implements DictService {

    private final SysDictTypeMapper dictTypeMapper;

    private final SysDictItemMapper dictItemMapper;

    @Override
    public List<DictTypeVO> listTypes() {
        return dictTypeMapper
                .selectList(
                        Wrappers.<SysDictType>lambdaQuery().orderByAsc(SysDictType::getDictType))
                .stream()
                .map(
                        type ->
                                DictTypeVO.builder()
                                        .dictType(type.getDictType())
                                        .dictName(type.getDictName())
                                        .remark(type.getRemark())
                                        .build())
                .toList();
    }

    @Override
    public List<DictItemVO> listItems(String dictType) {
        if (!StringUtils.hasText(dictType)) {
            return List.of();
        }
        return dictItemMapper
                .selectList(
                        Wrappers.<SysDictItem>lambdaQuery()
                                .eq(SysDictItem::getDictType, dictType)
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
                .toList();
    }
}
