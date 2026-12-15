package com.example.module.dict.service;

import com.example.module.dict.dto.DictItemAdminVO;
import com.example.module.dict.dto.DictItemSaveRequest;
import com.example.module.dict.dto.DictItemVO;
import com.example.module.dict.dto.DictTypeSaveRequest;
import com.example.module.dict.dto.DictTypeVO;
import java.util.List;

/**
 * 数据字典服务
 *
 * <p>字典是全项目枚举取值的权威源（数据库设计规范 §12），前端下拉、标签渲染与后端校验 都从这里取数，禁止在代码里硬编码枚举中文。
 *
 * <p>查询方法供登录页 / 注册页等公共场景使用；维护方法对应后台管理页，要求 {@code dict:manage} 权限。
 */
public interface DictService {

    /** 全部启用的字典类型 */
    List<DictTypeVO> listTypes();

    /** 某本字典的启用项（按 sort_no 升序） */
    List<DictItemVO> listItems(String dictType);

    /** 某本字典的全部项（含停用项，按 sort_no、id 升序），供后台维护页使用 */
    List<DictItemAdminVO> listItemsForAdmin(String dictType);

    /** 新建字典类型（编码全局唯一，含已逻辑删除的历史行） */
    void createType(DictTypeSaveRequest request);

    /** 修改字典类型（只改名称与说明，编码不可变更） */
    void updateType(String dictType, DictTypeSaveRequest request);

    /** 删除字典类型及其下全部字典项（均为逻辑删除） */
    void deleteType(String dictType);

    /** 在某本字典下新增字典项 */
    void createItem(String dictType, DictItemSaveRequest request);

    /** 修改字典项（只改标签 / 排序 / 启用状态，字典码不可变更） */
    void updateItem(String dictType, String itemValue, DictItemSaveRequest request);

    /** 删除字典项（逻辑删除） */
    void deleteItem(String dictType, String itemValue);
}
