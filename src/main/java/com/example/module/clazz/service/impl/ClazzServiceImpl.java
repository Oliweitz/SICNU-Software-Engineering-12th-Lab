package com.example.module.clazz.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.common.BizException;
import com.example.common.PageResult;
import com.example.common.ResultCode;
import com.example.common.enums.Role;
import com.example.module.clazz.dto.ClazzMemberVO;
import com.example.module.clazz.dto.ClazzSaveRequest;
import com.example.module.clazz.dto.ClazzStudentAddRequest;
import com.example.module.clazz.dto.ClazzVO;
import com.example.module.clazz.dto.StudentOptionVO;
import com.example.module.clazz.entity.Clazz;
import com.example.module.clazz.entity.ClazzStudent;
import com.example.module.clazz.mapper.ClazzMapper;
import com.example.module.clazz.mapper.ClazzStudentMapper;
import com.example.module.clazz.service.ClazzService;
import com.example.module.dict.dto.DictItemVO;
import com.example.module.dict.service.DictService;
import com.example.module.task.entity.Task;
import com.example.module.task.mapper.TaskMapper;
import com.example.module.user.entity.SysUser;
import com.example.module.user.mapper.UserMapper;
import com.example.module.user.service.RbacService;
import com.example.security.LoginUser;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/** 班级管理实现 */
@Service
@RequiredArgsConstructor
public class ClazzServiceImpl implements ClazzService {

    private final ClazzMapper clazzMapper;

    private final ClazzStudentMapper clazzStudentMapper;

    private final UserMapper userMapper;

    private final RbacService rbacService;

    private final DictService dictService;

    private final TaskMapper taskMapper;

    @Override
    public PageResult<ClazzVO> pageClazzes(
            String keyword, String course, long pageNum, long pageSize, LoginUser current) {
        LambdaQueryWrapper<Clazz> wrapper = Wrappers.lambdaQuery();
        if (StringUtils.hasText(keyword)) {
            wrapper.like(Clazz::getName, keyword.trim());
        }
        if (StringUtils.hasText(course)) {
            wrapper.eq(Clazz::getCourse, course.trim());
        }

        if (isAdmin(current)) {
            // 管理员：全部班级
        } else if (isTeacher(current)) {
            wrapper.eq(Clazz::getTeacherId, current.getId());
        } else {
            List<Long> joinedIds =
                    clazzStudentMapper
                            .selectList(
                                    Wrappers.<ClazzStudent>lambdaQuery()
                                            .eq(ClazzStudent::getStudentId, current.getId()))
                            .stream()
                            .map(ClazzStudent::getClazzId)
                            .distinct()
                            .toList();
            if (joinedIds.isEmpty()) {
                return new PageResult<>(0, List.of());
            }
            wrapper.in(Clazz::getId, joinedIds);
        }
        wrapper.orderByDesc(Clazz::getId);

        Page<Clazz> page = clazzMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        return new PageResult<>(page.getTotal(), enrich(page.getRecords()));
    }

    @Override
    public ClazzVO getDetail(Long id, LoginUser current) {
        Clazz clazz = findClazz(id);
        ensureVisible(clazz, current);
        return enrich(List.of(clazz)).get(0);
    }

    @Override
    @Transactional
    public Long create(ClazzSaveRequest request, LoginUser current) {
        requireManageRole(current);
        validateCourse(request.getCourse());

        Long teacherId =
                isAdmin(current) && request.getTeacherId() != null
                        ? request.getTeacherId()
                        : current.getId();
        SysUser teacher = userMapper.selectById(teacherId);
        if (teacher == null) {
            throw new BizException(ResultCode.BAD_REQUEST, "指定教师不存在");
        }
        if (!isAdmin(current) && !rbacService.listRoles(current.getId()).contains(Role.TEACHER)) {
            throw new BizException(ResultCode.FORBIDDEN, "只有教师或管理员可以创建班级");
        }

        Clazz clazz = new Clazz();
        clazz.setName(request.getName().trim());
        clazz.setCourse(request.getCourse().trim());
        clazz.setTeacherId(teacherId);
        clazzMapper.insert(clazz);
        return clazz.getId();
    }

    @Override
    @Transactional
    public void update(Long id, ClazzSaveRequest request, LoginUser current) {
        Clazz clazz = findClazz(id);
        requireAdminOrOwner(clazz, current);
        validateCourse(request.getCourse());

        clazz.setName(request.getName().trim());
        clazz.setCourse(request.getCourse().trim());
        if (isAdmin(current) && request.getTeacherId() != null) {
            if (userMapper.selectById(request.getTeacherId()) == null) {
                throw new BizException(ResultCode.BAD_REQUEST, "指定教师不存在");
            }
            clazz.setTeacherId(request.getTeacherId());
        }
        clazzMapper.updateById(clazz);
    }

    @Override
    @Transactional
    public void delete(Long id, LoginUser current) {
        Clazz clazz = findClazz(id);
        requireAdminOrOwner(clazz, current);
        Long tasks = taskMapper.selectCount(Wrappers.<Task>lambdaQuery().eq(Task::getClazzId, id));
        if (tasks > 0) {
            throw new BizException(ResultCode.CONFLICT, "班级下已有试讲任务，不能删除；请先关闭或处理相关任务");
        }
        clazzStudentMapper.delete(
                Wrappers.<ClazzStudent>lambdaQuery().eq(ClazzStudent::getClazzId, id));
        clazzMapper.deleteById(id);
    }

    @Override
    public PageResult<ClazzMemberVO> pageStudents(
            Long id, String keyword, long pageNum, long pageSize, LoginUser current) {
        Clazz clazz = findClazz(id);
        ensureVisible(clazz, current);

        LambdaQueryWrapper<ClazzStudent> wrapper =
                Wrappers.<ClazzStudent>lambdaQuery().eq(ClazzStudent::getClazzId, id);
        if (StringUtils.hasText(keyword)) {
            List<Long> matched =
                    userMapper
                            .selectList(
                                    Wrappers.<SysUser>lambdaQuery()
                                            .and(
                                                    w ->
                                                            w.like(
                                                                            SysUser::getUsername,
                                                                            keyword.trim())
                                                                    .or()
                                                                    .like(
                                                                            SysUser::getRealName,
                                                                            keyword.trim())))
                            .stream()
                            .map(SysUser::getId)
                            .toList();
            if (matched.isEmpty()) {
                return new PageResult<>(0, List.of());
            }
            wrapper.in(ClazzStudent::getStudentId, matched);
        }
        wrapper.orderByDesc(ClazzStudent::getId);
        Page<ClazzStudent> page =
                clazzStudentMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        return new PageResult<>(page.getTotal(), toMembers(page.getRecords()));
    }

    @Override
    @Transactional
    public void addStudents(Long id, ClazzStudentAddRequest request, LoginUser current) {
        Clazz clazz = findClazz(id);
        requireAdminOrOwner(clazz, current);

        for (Long studentId : request.getStudentIds().stream().distinct().toList()) {
            SysUser student = userMapper.selectById(studentId);
            if (student == null) {
                throw new BizException(ResultCode.BAD_REQUEST, "学生不存在：" + studentId);
            }
            if (!rbacService.listRoles(studentId).contains(Role.STUDENT)) {
                throw new BizException(ResultCode.BAD_REQUEST, student.getRealName() + " 不是师范生账号");
            }
            Long exists =
                    clazzStudentMapper.selectCount(
                            Wrappers.<ClazzStudent>lambdaQuery()
                                    .eq(ClazzStudent::getClazzId, id)
                                    .eq(ClazzStudent::getStudentId, studentId));
            if (exists == 0) {
                ClazzStudent relation = new ClazzStudent();
                relation.setClazzId(id);
                relation.setStudentId(studentId);
                clazzStudentMapper.insert(relation);
            }
        }
    }

    @Override
    @Transactional
    public void removeStudent(Long id, Long studentId, LoginUser current) {
        Clazz clazz = findClazz(id);
        requireAdminOrOwner(clazz, current);
        int deleted =
                clazzStudentMapper.delete(
                        Wrappers.<ClazzStudent>lambdaQuery()
                                .eq(ClazzStudent::getClazzId, id)
                                .eq(ClazzStudent::getStudentId, studentId));
        if (deleted == 0) {
            throw new BizException(ResultCode.NOT_FOUND, "该学生不在班级中");
        }
    }

    @Override
    public List<StudentOptionVO> searchStudents(String keyword) {
        LambdaQueryWrapper<SysUser> wrapper = Wrappers.lambdaQuery();
        if (StringUtils.hasText(keyword)) {
            wrapper.and(
                    w ->
                            w.like(SysUser::getUsername, keyword.trim())
                                    .or()
                                    .like(SysUser::getRealName, keyword.trim()));
        }
        wrapper.orderByAsc(SysUser::getId).last("LIMIT 20");
        return userMapper.selectList(wrapper).stream()
                .filter(user -> rbacService.listRoles(user.getId()).contains(Role.STUDENT))
                .map(
                        user ->
                                StudentOptionVO.builder()
                                        .id(user.getId())
                                        .username(user.getUsername())
                                        .realName(user.getRealName())
                                        .major(user.getMajor())
                                        .grade(user.getGrade())
                                        .build())
                .toList();
    }

    private List<ClazzVO> enrich(List<Clazz> clazzes) {
        if (clazzes.isEmpty()) {
            return List.of();
        }
        Set<Long> teacherIds =
                clazzes.stream()
                        .map(Clazz::getTeacherId)
                        .filter(Objects::nonNull)
                        .collect(Collectors.toSet());
        Map<Long, SysUser> teachers =
                teacherIds.isEmpty()
                        ? Collections.emptyMap()
                        : userMapper.selectBatchIds(teacherIds).stream()
                                .collect(Collectors.toMap(SysUser::getId, Function.identity()));

        QueryWrapper<ClazzStudent> countWrapper = new QueryWrapper<>();
        countWrapper
                .select("clazz_id", "COUNT(*) AS student_count")
                .in("clazz_id", clazzes.stream().map(Clazz::getId).toList())
                .groupBy("clazz_id");
        Map<Long, Long> counts =
                clazzStudentMapper.selectMaps(countWrapper).stream()
                        .collect(
                                Collectors.toMap(
                                        row -> toLong(row.get("clazz_id")),
                                        row -> toLong(row.get("student_count")),
                                        (left, right) -> left));

        return clazzes.stream()
                .map(
                        clazz -> {
                            SysUser teacher = teachers.get(clazz.getTeacherId());
                            return ClazzVO.builder()
                                    .id(clazz.getId())
                                    .name(clazz.getName())
                                    .course(clazz.getCourse())
                                    .teacherId(clazz.getTeacherId())
                                    .teacherName(
                                            teacher == null
                                                    ? null
                                                    : StringUtils.hasText(teacher.getRealName())
                                                            ? teacher.getRealName()
                                                            : teacher.getUsername())
                                    .studentCount(counts.getOrDefault(clazz.getId(), 0L))
                                    .createdAt(clazz.getCreatedAt())
                                    .build();
                        })
                .toList();
    }

    private List<ClazzMemberVO> toMembers(List<ClazzStudent> relations) {
        if (relations.isEmpty()) {
            return List.of();
        }
        Map<Long, SysUser> users =
                userMapper
                        .selectBatchIds(
                                relations.stream()
                                        .map(ClazzStudent::getStudentId)
                                        .distinct()
                                        .toList())
                        .stream()
                        .collect(Collectors.toMap(SysUser::getId, Function.identity()));
        return relations.stream()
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
    }

    private Clazz findClazz(Long id) {
        Clazz clazz = id == null ? null : clazzMapper.selectById(id);
        if (clazz == null) {
            throw new BizException(ResultCode.NOT_FOUND, "班级不存在");
        }
        return clazz;
    }

    private void validateCourse(String course) {
        List<DictItemVO> items = dictService.listItems("subject");
        boolean valid = items.stream().anyMatch(item -> item.getValue().equals(course.trim()));
        if (!valid) {
            throw new BizException(ResultCode.BAD_REQUEST, "课程取值不合法：" + course);
        }
    }

    private void requireManageRole(LoginUser current) {
        requireLogin(current);
        if (!isAdmin(current) && !isTeacher(current)) {
            throw new BizException(ResultCode.FORBIDDEN, "只有教师或管理员可以管理班级");
        }
    }

    private void requireAdminOrOwner(Clazz clazz, LoginUser current) {
        requireLogin(current);
        if (!isAdmin(current) && !Objects.equals(clazz.getTeacherId(), current.getId())) {
            throw new BizException(ResultCode.FORBIDDEN, "只能管理自己带的班级");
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
            throw new BizException(ResultCode.FORBIDDEN, "无权查看该班级");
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

    private boolean isTeacher(LoginUser current) {
        return current.getRoles() != null && current.getRoles().contains(Role.TEACHER.name());
    }

    private long toLong(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }
}
