package com.example.module.trial.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.module.trial.entity.Trial;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Param;

/** 试讲记录 Mapper */
public interface TrialMapper extends BaseMapper<Trial> {

    /** 物理删除刚插入但评测失败的试讲记录，避免占用 (task_id, student_id) 唯一键阻止重试 */
    @Delete("DELETE FROM trial WHERE id = #{id}")
    int hardDeleteById(@Param("id") Long id);
}
