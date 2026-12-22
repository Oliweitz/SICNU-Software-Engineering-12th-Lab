package com.example.module.clazz.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.common.BizException;
import com.example.common.PageResult;
import com.example.common.ResultCode;
import com.example.common.enums.Role;
import com.example.module.clazz.dto.ClazzGroupMemberAddRequest;
import com.example.module.clazz.dto.ClazzGroupSaveRequest;
import com.example.module.clazz.dto.ClazzGroupVO;
import com.example.module.clazz.dto.ClazzMemberVO;
import com.example.module.clazz.entity.Clazz;
import com.example.module.clazz.entity.ClazzGroup;
import com.example.module.clazz.entity.ClazzGroupStudent;
import com.example.module.clazz.entity.ClazzStudent;
import com.example.module.clazz.mapper.ClazzGroupMapper;
import com.example.module.clazz.mapper.ClazzGroupStudentMapper;
import com.example.module.clazz.mapper.ClazzMapper;
import com.example.module.clazz.mapper.ClazzStudentMapper;
import com.example.module.clazz.service.ClazzGroupService;
import com.example.module.task.entity.Task;
import com.example.module.task.mapper.TaskMapper;
import com.example.module.user.entity.SysUser;
import com.example.module.user.mapper.UserMapper;
import com.example.security.LoginUser;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/** 班级小组实现：小组属于班级，权限与班级一致（管理员 / 带班教师写，班级成员读） */
@Slf4j
@Service
@RequiredArgsConstructor
public class ClazzGroupServiceImpl implements ClazzGroupService {

    /*
     * 代码导读（小组训练）：
     * 1. 调用链：Classes.vue 的小组抽屉 → src/api/clazz.ts → ClazzGroupController → 本类；
     * 2. 本类只维护 clazz_group 与 clazz_group_student：建组、改名、删组、成员分页、成员增删；
     * 3. 权限分两层：ensureVisible 管班级可见性，requireAdminOrOwner 管管理员/班主任操作；
     * 4. 建组检查同班重名；删组前查 task.group_id，仍有任务绑定就拒绝，避免任务失去目标；
     * 5. 添加成员先确认学生在本班，重复关系直接跳过，保证重复调用幂等；
     * 6. 学生任务列表/详情/提交的小组口径不在这里，分别由 TaskAudience、TaskServiceImpl、TrialServiceImpl 校验。
     */
    private final ClazzGroupMapper groupMapper;

    private final ClazzGroupStudentMapper groupStudentMapper;

    private final ClazzStudentMapper clazzStudentMapper;

    private final ClazzMapper clazzMapper;

    private final UserMapper userMapper;

    private final TaskMapper taskMapper;

    @Override
    public List<ClazzGroupVO> listGroups(Long clazzId, LoginUser current) {
        Clazz clazz = findClazz(clazzId);
        ensureVisible(clazz, current);
        List<ClazzGroup> groups =
                groupMapper.selectList(
                        Wrappers.<ClazzGroup>lambdaQuery()
                                .eq(ClazzGroup::getClazzId, clazzId)
                                .orderByAsc(ClazzGroup::getId));
        if (groups.isEmpty()) {
            return List.of();
        }
        Map<Long, Long> counts =
                groupStudentMapper
                        .selectList(
                                Wrappers.<ClazzGroupStudent>lambdaQuery()
                                        .in(
                                                ClazzGroupStudent::getGroupId,
                                                groups.stream().map(ClazzGroup::getId).toList()))
                        .stream()
                        .collect(
                                Collectors.groupingBy(
                                        ClazzGroupStudent::getGroupId, Collectors.counting()));
        return groups.stream()
                .map(
                        group ->
                                ClazzGroupVO.builder()
                                        .id(group.getId())
                                        .clazzId(group.getClazzId())
                                        .name(group.getName())
                                        .memberCount(counts.getOrDefault(group.getId(), 0L))
                                        .build())
                .toList();
    }

    @Override
    @Transactional
    public Long create(Long clazzId, ClazzGroupSaveRequest request, LoginUser current) {
        Clazz clazz = findClazz(clazzId);
        requireAdminOrOwner(clazz, current);
        String name = normalizeName(request.getName());
        Long exists =
                groupMapper.selectCount(
                        Wrappers.<ClazzGroup>lambdaQuery()
                                .eq(ClazzGroup::getClazzId, clazzId)
                                .eq(ClazzGroup::getName, name));
        if (exists > 0) {
            throw new BizException(ResultCode.CONFLICT, "该班级已有同名小组：" + name);
        }
        ClazzGroup group = new ClazzGroup();
        group.setClazzId(clazzId);
        group.setName(name);
        groupMapper.insert(group);
        return group.getId();
    }

    @Override
    @Transactional
    public void rename(Long groupId, ClazzGroupSaveRequest request, LoginUser current) {
        ClazzGroup group = findGroup(groupId);
        requireAdminOrOwner(findClazz(group.getClazzId()), current);
        String name = normalizeName(request.getName());
        Long exists =
                groupMapper.selectCount(
                        Wrappers.<ClazzGroup>lambdaQuery()
                                .eq(ClazzGroup::getClazzId, group.getClazzId())
                                .eq(ClazzGroup::getName, name)
                                .ne(ClazzGroup::getId, groupId));
        if (exists > 0) {
            throw new BizException(ResultCode.CONFLICT, "该班级已有同名小组：" + name);
        }
        group.setName(name);
        groupMapper.updateById(group);
    }

    @Override
    @Transactional
    public void delete(Long groupId, LoginUser current) {
        ClazzGroup group = findGroup(groupId);
        requireAdminOrOwner(findClazz(group.getClazzId()), current);
        Long boundTasks =
                taskMapper.selectCount(Wrappers.<Task>lambdaQuery().eq(Task::getGroupId, groupId));
        if (boundTasks > 0) {
            // 任务已绑定小组：直接删组会让任务失去目标。要求先解绑（改成全班）再删，避免隐式改语义
            throw new BizException(
                    ResultCode.CONFLICT, "该小组还有 " + boundTasks + " 个任务绑定，请先把任务改为全班后再删除");
        }
        groupStudentMapper.delete(
                Wrappers.<ClazzGroupStudent>lambdaQuery()
                        .eq(ClazzGroupStudent::getGroupId, groupId));
        groupMapper.deleteById(groupId);
    }

    @Override
    public PageResult<ClazzMemberVO> pageMembers(
            Long groupId, String keyword, long pageNum, long pageSize, LoginUser current) {
        ClazzGroup group = findGroup(groupId);
        ensureVisible(findClazz(group.getClazzId()), current);

        LambdaQueryWrapper<ClazzGroupStudent> wrapper = Wrappers.lambdaQuery();
        wrapper.eq(ClazzGroupStudent::getGroupId, groupId);
        if (StringUtils.hasText(keyword)) {
            List<Long> matched =
                    userMapper
                            .selectList(
                                    Wrappers.<SysUser>lambdaQuery()
                                            .like(SysUser::getUsername, keyword.trim())
                                            .or()
                                            .like(SysUser::getRealName, keyword.trim()))
                            .stream()
                            .map(SysUser::getId)
                            .toList();
            if (matched.isEmpty()) {
                return new PageResult<>(0, List.of());
            }
            wrapper.in(ClazzGroupStudent::getStudentId, matched);
        }
        wrapper.orderByAsc(ClazzGroupStudent::getStudentId);

        Page<ClazzGroupStudent> page =
                groupStudentMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        Map<Long, SysUser> users =
                page.getRecords().isEmpty()
                        ? Map.of()
                        : userMapper
                                .selectBatchIds(
                                        page.getRecords().stream()
                                                .map(ClazzGroupStudent::getStudentId)
                                                .toList())
                                .stream()
                                .collect(Collectors.toMap(SysUser::getId, Function.identity()));
        List<ClazzMemberVO> records =
                page.getRecords().stream()
                        .map(
                                relation -> {
                                    SysUser user = users.get(relation.getStudentId());
                                    return ClazzMemberVO.builder()
                                            .studentId(relation.getStudentId())
                                            .username(user == null ? null : user.getUsername())
                                            .realName(user == null ? null : user.getRealName())
                                            .major(user == null ? null : user.getMajor())
                                            .grade(user == null ? null : user.getGrade())
                                            .joinedAt(relation.getCreatedAt())
                                            .build();
                                })
                        .toList();
        return new PageResult<>(page.getTotal(), records);
    }

    @Override
    @Transactional
    public void addMembers(Long groupId, ClazzGroupMemberAddRequest request, LoginUser current) {
        ClazzGroup group = findGroup(groupId);
        Clazz clazz = findClazz(group.getClazzId());
        requireAdminOrOwner(clazz, current);

        for (Long studentId : request.getStudentIds().stream().distinct().toList()) {
            Long inClazz =
                    clazzStudentMapper.selectCount(
                            Wrappers.<ClazzStudent>lambdaQuery()
                                    .eq(ClazzStudent::getClazzId, clazz.getId())
                                    .eq(ClazzStudent::getStudentId, studentId));
            if (inClazz == 0) {
                throw new BizException(ResultCode.BAD_REQUEST, "学生 " + studentId + " 不在本班，不能加入小组");
            }
            Long exists =
                    groupStudentMapper.selectCount(
                            Wrappers.<ClazzGroupStudent>lambdaQuery()
                                    .eq(ClazzGroupStudent::getGroupId, groupId)
                                    .eq(ClazzGroupStudent::getStudentId, studentId));
            if (exists > 0) {
                // 幂等：重复添加直接跳过，方便前端「全选后再加」
                continue;
            }
            ClazzGroupStudent relation = new ClazzGroupStudent();
            relation.setGroupId(groupId);
            relation.setStudentId(studentId);
            groupStudentMapper.insert(relation);
        }
    }

    @Override
    @Transactional
    public void removeMember(Long groupId, Long studentId, LoginUser current) {
        ClazzGroup group = findGroup(groupId);
        requireAdminOrOwner(findClazz(group.getClazzId()), current);
        int deleted =
                groupStudentMapper.delete(
                        Wrappers.<ClazzGroupStudent>lambdaQuery()
                                .eq(ClazzGroupStudent::getGroupId, groupId)
                                .eq(ClazzGroupStudent::getStudentId, studentId));
        if (deleted == 0) {
            throw new BizException(ResultCode.NOT_FOUND, "该学生不在小组中");
        }
    }

    private ClazzGroup findGroup(Long groupId) {
        ClazzGroup group = groupId == null ? null : groupMapper.selectById(groupId);
        if (group == null) {
            throw new BizException(ResultCode.NOT_FOUND, "小组不存在");
        }
        return group;
    }

    private Clazz findClazz(Long clazzId) {
        Clazz clazz = clazzId == null ? null : clazzMapper.selectById(clazzId);
        if (clazz == null) {
            throw new BizException(ResultCode.NOT_FOUND, "班级不存在");
        }
        return clazz;
    }

    private String normalizeName(String name) {
        if (!StringUtils.hasText(name)) {
            throw new BizException(ResultCode.BAD_REQUEST, "小组名称不能为空");
        }
        String value = name.trim();
        if (value.length() > 50) {
            throw new BizException(ResultCode.BAD_REQUEST, "小组名称最多 50 个字符");
        }
        return value;
    }

    private void requireAdminOrOwner(Clazz clazz, LoginUser current) {
        requireLogin(current);
        if (!isAdmin(current) && !Objects.equals(clazz.getTeacherId(), current.getId())) {
            throw new BizException(ResultCode.FORBIDDEN, "只能管理自己带的班级的小组");
        }
    }

    private void ensureVisible(Clazz clazz, LoginUser current) {
        requireLogin(current);
        if (isAdmin(current) || Objects.equals(clazz.getTeacherId(), current.getId())) {
            return;
        }
        Long member =
                clazzStudentMapper.selectCount(
                        Wrappers.<ClazzStudent>lambdaQuery()
                                .eq(ClazzStudent::getClazzId, clazz.getId())
                                .eq(ClazzStudent::getStudentId, current.getId()));
        if (member == 0) {
            throw new BizException(ResultCode.FORBIDDEN, "无权查看该班级的小组");
        }
    }

    private void requireLogin(LoginUser current) {
        if (current == null || current.getId() == null) {
            throw new BizException(ResultCode.UNAUTHORIZED, "未登录");
        }
    }

    private boolean isAdmin(LoginUser current) {
        return current.getRoles() != null && current.getRoles().contains(Role.ADMIN.name());
    }
}
