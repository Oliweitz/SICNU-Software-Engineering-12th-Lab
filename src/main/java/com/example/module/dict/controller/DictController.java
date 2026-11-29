package com.example.module.dict.controller;

import com.example.common.Result;
import com.example.module.dict.dto.DictItemVO;
import com.example.module.dict.dto.DictTypeVO;
import com.example.module.dict.service.DictService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 数据字典查询接口（见 docs/技术方案.md §7）
 *
 * <p>字典为只读公共数据，登录页 / 注册页也需要，故挂在认证白名单中（仅 GET）。 维护接口（dict:manage）随迭代 3 后台管理交付。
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
}
