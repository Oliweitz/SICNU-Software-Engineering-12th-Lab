package com.example.module.task.service;

import com.example.common.PageResult;
import com.example.module.task.dto.TaskQuery;
import com.example.module.task.dto.TaskSaveRequest;
import com.example.module.task.dto.TaskVO;
import com.example.security.LoginUser;

/**
 * 试讲任务服务（UC-T02 发布任务 / UC-S03 领取任务）
 *
 * <p>可见范围：管理员全部；教师本人发布的；学生所在班级的已发布任务。
 */
public interface TaskService {

    PageResult<TaskVO> pageTasks(TaskQuery query, LoginUser current);

    TaskVO getDetail(Long id, LoginUser current);

    Long create(TaskSaveRequest request, LoginUser current);

    void update(Long id, TaskSaveRequest request, LoginUser current);

    void close(Long id, LoginUser current);

    void delete(Long id, LoginUser current);
}
