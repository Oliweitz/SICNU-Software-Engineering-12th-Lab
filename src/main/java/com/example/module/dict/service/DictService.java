package com.example.module.dict.service;

import com.example.module.dict.dto.DictItemVO;
import com.example.module.dict.dto.DictTypeVO;
import java.util.List;

/**
 * 数据字典只读服务
 *
 * <p>字典是全项目枚举取值的权威源（数据库设计规范 §12），前端下拉、标签渲染与后端校验 都从这里取数，禁止在代码里硬编码枚举中文。
 */
public interface DictService {

    /** 全部启用的字典类型 */
    List<DictTypeVO> listTypes();

    /** 某本字典的启用项（按 sort_no 升序） */
    List<DictItemVO> listItems(String dictType);
}
