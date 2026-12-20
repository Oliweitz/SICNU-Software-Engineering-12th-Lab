package com.example.module.shadowing.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.module.shadowing.entity.ShadowingRecord;
import org.apache.ibatis.annotations.Mapper;

/** 跟读训练记录 Mapper */
@Mapper
public interface ShadowingRecordMapper extends BaseMapper<ShadowingRecord> {}
