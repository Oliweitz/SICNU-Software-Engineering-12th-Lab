package com.example.module.dict.controller;

import com.example.common.Result;
import com.example.module.dict.dto.DictItemAdminVO;
import com.example.module.dict.dto.DictItemSaveRequest;
import com.example.module.dict.dto.DictItemVO;
import com.example.module.dict.dto.DictTypeSaveRequest;
import com.example.module.dict.dto.DictTypeVO;
import com.example.module.dict.service.DictService;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 数据字典接口（见 docs/技术方案.md §7）
 *
 * <p>字典为只读公共数据，登录页 / 注册页也需要，故 {@code GET /api/v1/dicts} 与 {@code GET /api/v1/dicts/{dictType}}
 * 挂在认证白名单中；维护接口（dict:manage）与含停用项的管理查询（dict:read） 已在迭代 3 后台管理中交付。
 */
@RestController
@RequestMapping("/api/v1/dicts")
@RequiredArgsConstructor
public class DictController {

    private final DictService dictService;

    /** 全部字典类型 */
    @GetMapping
    public Result<List<DictTypeVO>> types() {
        return Result.ok(dictService.listTypes());
    }

    /** 某本字典的启用项 */
    @GetMapping("/{dictType}")
    public Result<List<DictItemVO>> items(@PathVariable String dictType) {
        return Result.ok(dictService.listItems(dictType));
    }

    /** 某本字典的全部项（含停用项，后台维护页使用） */
    @GetMapping("/{dictType}/items")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).DICT_READ)")
    public Result<List<DictItemAdminVO>> itemsForAdmin(@PathVariable String dictType) {
        return Result.ok(dictService.listItemsForAdmin(dictType));
    }

    /** 新建字典类型 */
    @PostMapping
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).DICT_MANAGE)")
    public Result<Void> createType(@Valid @RequestBody DictTypeSaveRequest request) {
        dictService.createType(request);
        return Result.ok();
    }

    /** 修改字典类型（只改名称与说明） */
    @PutMapping("/{dictType}")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).DICT_MANAGE)")
    public Result<Void> updateType(
            @PathVariable String dictType, @Valid @RequestBody DictTypeSaveRequest request) {
        dictService.updateType(dictType, request);
        return Result.ok();
    }

    /** 删除字典类型及其下全部字典项 */
    @DeleteMapping("/{dictType}")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).DICT_MANAGE)")
    public Result<Void> deleteType(@PathVariable String dictType) {
        dictService.deleteType(dictType);
        return Result.ok();
    }

    /** 新增字典项 */
    @PostMapping("/{dictType}/items")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).DICT_MANAGE)")
    public Result<Void> createItem(
            @PathVariable String dictType, @Valid @RequestBody DictItemSaveRequest request) {
        dictService.createItem(dictType, request);
        return Result.ok();
    }

    /** 修改字典项（只改标签 / 排序 / 启用状态） */
    @PutMapping("/{dictType}/items/{itemValue}")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).DICT_MANAGE)")
    public Result<Void> updateItem(
            @PathVariable String dictType,
            @PathVariable String itemValue,
            @Valid @RequestBody DictItemSaveRequest request) {
        dictService.updateItem(dictType, itemValue, request);
        return Result.ok();
    }

    /** 删除字典项 */
    @DeleteMapping("/{dictType}/items/{itemValue}")
    @PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).DICT_MANAGE)")
    public Result<Void> deleteItem(@PathVariable String dictType, @PathVariable String itemValue) {
        dictService.deleteItem(dictType, itemValue);
        return Result.ok();
    }
}
