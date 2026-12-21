package com.example.module.clazz.service;

import com.example.common.PageResult;
import com.example.module.clazz.dto.ClazzMemberVO;
import com.example.module.clazz.dto.ClazzSaveRequest;
import com.example.module.clazz.dto.ClazzStudentAddRequest;
import com.example.module.clazz.dto.ClazzVO;
import com.example.module.clazz.dto.StudentOptionVO;
import com.example.security.LoginUser;
import java.util.List;

/**
 * 班级管理服务（UC-T01 / UC-S02）
 *
 * <p>数据可见范围：管理员看全部；教师看自己带的班级；学生看自己已加入的班级。 写操作仅限管理员或班级带班教师。
 */
public interface ClazzService {

    PageResult<ClazzVO> pageClazzes(
            String keyword, String course, long pageNum, long pageSize, LoginUser current);

    ClazzVO getDetail(Long id, LoginUser current);

    Long create(ClazzSaveRequest request, LoginUser current);

    void update(Long id, ClazzSaveRequest request, LoginUser current);

    void delete(Long id, LoginUser current);

    PageResult<ClazzMemberVO> pageStudents(
            Long id, String keyword, long pageNum, long pageSize, LoginUser current);

    void addStudents(Long id, ClazzStudentAddRequest request, LoginUser current);

    void removeStudent(Long id, Long studentId, LoginUser current);

    /** 教师添加成员时的学生搜索（仅返回 STUDENT 角色用户） */
    List<StudentOptionVO> searchStudents(String keyword);
}
