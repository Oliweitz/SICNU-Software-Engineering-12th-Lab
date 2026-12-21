package com.example.contract;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.restassured.response.Response;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 认证接口契约测试（TC-A01 ~ TC-A06，见 docs/功能测试报告.md 第四章） */
class AuthContractTest {

    @BeforeAll
    static void checkServer() {
        ApiContractSupport.assumeServerUp();
    }

    @Test
    @DisplayName("TC-A01 图形验证码：返回 captchaId + PNG base64，且响应体为 {code,message,data}")
    void captchaContract() {
        Response response = ApiContractSupport.getAnonymous("/api/v1/auth/captcha");

        assertEquals(200, response.statusCode());
        assertEquals(0, response.jsonPath().getInt("code"));
        assertEquals("成功", response.jsonPath().getString("message"));
        String captchaId = response.jsonPath().getString("data.captchaId");
        assertNotNull(captchaId, "data.captchaId 不应为空");
        assertTrue(
                response.jsonPath().getString("data.image").startsWith("data:image/png;base64,"),
                "data.image 应为可直接用于 img src 的 base64 PNG");
        assertTrue(response.jsonPath().getInt("data.expireSeconds") > 0, "有效期应为正数");
    }

    @Test
    @DisplayName("TC-A02 验证码错误：业务码 1001 且 HTTP 200（前端按 body.code 提示）")
    void loginWithWrongCaptcha() {
        String[] captcha = ApiContractSupport.fetchCaptcha();

        Response response =
                ApiContractSupport.postLogin(
                        ApiContractSupport.STUDENT,
                        ApiContractSupport.STUDENT_PASSWORD,
                        captcha[0],
                        "0000");

        assertEquals(200, response.statusCode(), "参数类业务错误应保持 HTTP 200");
        assertEquals(1001, response.jsonPath().getInt("code"));
        assertTrue(
                response.jsonPath().getString("message").contains("验证码"),
                "提示应指向验证码，实际：" + response.jsonPath().getString("message"));
    }

    @Test
    @DisplayName("TC-A03 正确凭据登录：返回令牌、角色与权限")
    void loginSuccess() {
        String token =
                ApiContractSupport.login(
                        ApiContractSupport.STUDENT, ApiContractSupport.STUDENT_PASSWORD);
        String[] captcha = ApiContractSupport.fetchCaptcha();
        Response response =
                ApiContractSupport.postLogin(
                        ApiContractSupport.STUDENT,
                        ApiContractSupport.STUDENT_PASSWORD,
                        captcha[0],
                        captcha[1]);

        assertEquals(0, response.jsonPath().getInt("code"));
        assertEquals("Bearer", response.jsonPath().getString("data.tokenType"));
        assertEquals(ApiContractSupport.STUDENT, response.jsonPath().getString("data.username"));
        assertTrue(response.jsonPath().getLong("data.expiresIn") > 0, "有效期（秒）应为正数");
        assertFalse(
                response.jsonPath().getList("data.permissions").isEmpty(), "登录响应应携带权限码，前端据此渲染菜单");
        assertFalse(token.isBlank());
    }

    @Test
    @DisplayName("TC-A04 密码错误：HTTP 401 且业务码 1002")
    void loginWithWrongPassword() {
        String[] captcha = ApiContractSupport.fetchCaptcha();

        Response response =
                ApiContractSupport.postLogin(
                        ApiContractSupport.STUDENT, "wrong-password", captcha[0], captcha[1]);

        assertEquals(401, response.statusCode(), "认证失败应映射为 HTTP 401");
        assertEquals(1002, response.jsonPath().getInt("code"));
    }

    @Test
    @DisplayName("TC-A05 必填校验：缺 password 返回 1001 且提示字段名")
    void loginValidation() {
        String[] captcha = ApiContractSupport.fetchCaptcha();

        Response response =
                ApiContractSupport.postLogin(
                        ApiContractSupport.STUDENT, "", captcha[0], captcha[1]);

        assertEquals(1001, response.jsonPath().getInt("code"));
        assertTrue(
                response.jsonPath().getString("message").contains("password"),
                "校验提示应包含字段名，实际：" + response.jsonPath().getString("message"));
    }

    @Test
    @DisplayName("TC-A06 未登录访问受保护接口：HTTP 401 且业务码 1002")
    void anonymousAccessRejected() {
        Response response = ApiContractSupport.getAnonymous("/api/v1/trials");

        assertEquals(401, response.statusCode());
        assertEquals(1002, response.jsonPath().getInt("code"));
    }

    @Test
    @DisplayName("TC-A07 令牌被篡改：HTTP 401，无法伪造身份")
    void tamperedTokenRejected() {
        String token =
                ApiContractSupport.login(
                        ApiContractSupport.STUDENT, ApiContractSupport.STUDENT_PASSWORD);
        String tampered = token.substring(0, token.length() - 3) + "abc";

        Response response = ApiContractSupport.getWithToken("/api/v1/rbac/me", tampered);

        assertEquals(401, response.statusCode());
        assertEquals(1002, response.jsonPath().getInt("code"));
    }
}
