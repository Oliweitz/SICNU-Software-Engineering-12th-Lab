package com.example.module.clazz.service;

import com.example.common.PageResult;
import com.example.module.clazz.dto.ClazzGroupMemberAddRequest;
import com.example.module.clazz.dto.ClazzGroupSaveRequest;
import com.example.module.clazz.dto.ClazzGroupVO;
import com.example.module.clazz.dto.ClazzMemberVO;
import com.example.security.LoginUser;
import java.util.List;

/**
 * 班级小组服务（题目需求 1.3「小组训练」的落点）
 *
 * <p>小组是班级内部的子集：教师可建组、调整成员；发布任务时可指定只发给某个小组 （{@code task.group_id}），学生端只看到「全班任务 + 自己所在小组的任务」。
 *
 * <p>权限：读沿用班级可见范围（管理员 / 带班教师 / 本班学生）；写要求管理员或带班教师。
 */
public interface ClazzGroupService {

    /** 某班级的小组列表（含成员数） */
    List<ClazzGroupVO> listGroups(Long clazzId, LoginUser current);

    /** 新建小组 */
    Long create(Long clazzId, ClazzGroupSaveRequest request, LoginUser current);

    /** 重命名小组 */
    void rename(Long groupId, ClazzGroupSaveRequest request, LoginUser current);

    /** 删除小组（小组与任务绑定关系一并解除：任务改回全班可见前需先确认无任务绑定） */
    void delete(Long groupId, LoginUser current);

    /** 小组成员分页 */
    PageResult<ClazzMemberVO> pageMembers(
            Long groupId, String keyword, long pageNum, long pageSize, LoginUser current);

    /** 批量加入成员（只允许本班学生，已加入的自动跳过） */
    void addMembers(Long groupId, ClazzGroupMemberAddRequest request, LoginUser current);

    /** 移出成员 */
    void removeMember(Long groupId, Long studentId, LoginUser current);
}
