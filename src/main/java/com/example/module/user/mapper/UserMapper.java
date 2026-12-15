package com.example.module.user.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.module.user.entity.SysUser;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * 用户 Mapper（Mapper 扫描配置见 Application 的 @MapperScan）
 *
 * <p>单表 CRUD 直接使用 MyBatis-Plus BaseMapper；复杂查询在 resources/mapper 下写 XML（见 docs/代码规范.md 第 5 节）。
 *
 * <p>注意：{@code @TableLogic} 只会为 MyBatis-Plus 自动生成的语句追加 {@code deleted = 0}， 本类手写 SQL
 * 均显式列全字段并自行决定是否过滤 {@code deleted}， 用于「包含已删除」的冲突检测、列表查看与恢复。
 */
public interface UserMapper extends BaseMapper<SysUser> {

    /**
     * 按登录名查用户（含已逻辑删除，按 id 升序取第一条）
     *
     * <p>用途：新建用户触发唯一键冲突时，判断占用该登录名的是否为已删除账号。
     */
    @Select(
            "SELECT id, username, password, real_name, major, grade, phone, email, token_version,"
                    + " created_at, updated_at, deleted FROM sys_user"
                    + " WHERE username = #{username} ORDER BY id LIMIT 1")
    SysUser selectByUsernameIncludeDeleted(@Param("username") String username);

    /**
     * 按手机号查用户（含已逻辑删除，按 id 升序取第一条）
     *
     * <p>用途：uk_phone 唯一键冲突时判断占用者是否为已删除账号。
     */
    @Select(
            "SELECT id, username, password, real_name, major, grade, phone, email, token_version,"
                    + " created_at, updated_at, deleted FROM sys_user"
                    + " WHERE phone = #{phone} ORDER BY id LIMIT 1")
    SysUser selectByPhoneIncludeDeleted(@Param("phone") String phone);

    /**
     * 按邮箱查用户（含已逻辑删除，按 id 升序取第一条）
     *
     * <p>用途：uk_email 唯一键冲突时判断占用者是否为已删除账号。
     */
    @Select(
            "SELECT id, username, password, real_name, major, grade, phone, email, token_version,"
                    + " created_at, updated_at, deleted FROM sys_user"
                    + " WHERE email = #{email} ORDER BY id LIMIT 1")
    SysUser selectByEmailIncludeDeleted(@Param("email") String email);

    /**
     * 分页查询用户（可选择包含已逻辑删除的账号）
     *
     * <p>即使用户已被删除也返回其 {@code deleted} 值，供前端以灰色标签区分。
     *
     * @param page 分页参数（由 MyBatis-Plus 分页插件改写 SQL）
     * @param keyword 登录名 / 真实姓名模糊关键词，为空时不过滤
     */
    @Select(
            "<script>"
                    + "SELECT id, username, password, real_name, major, grade, phone, email,"
                    + " token_version, created_at, updated_at, deleted FROM sys_user"
                    + "<where>"
                    + "<if test=\"keyword != null and keyword != ''\">"
                    + "(username LIKE CONCAT('%', #{keyword}, '%')"
                    + " OR real_name LIKE CONCAT('%', #{keyword}, '%'))"
                    + "</if>"
                    + "</where>"
                    + " ORDER BY id"
                    + "</script>")
    Page<SysUser> selectPageIncludeDeleted(Page<SysUser> page, @Param("keyword") String keyword);

    /**
     * 恢复逻辑删除的用户（仅当当前处于已删除状态时生效）
     *
     * @return 受影响行数：1 表示恢复成功，0 表示用户不存在或未被删除
     */
    @Update("UPDATE sys_user SET deleted = 0, updated_at = NOW() WHERE id = #{id} AND deleted = 1")
    int restoreById(@Param("id") Long id);
}
