package com.example.contract;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.restassured.http.ContentType;
import io.restassured.response.Response;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 业务接口契约与权限矩阵测试（TC-B01 ~ TC-B07，见 docs/功能测试报告.md 第四章） */
class BusinessContractTest {

    private static String studentToken;

    @BeforeAll
    static void checkServer() {
        ApiContractSupport.assumeServerUp();
        studentToken =
                ApiContractSupport.login(
                        ApiContractSupport.STUDENT, ApiContractSupport.STUDENT_PASSWORD);
    }

    @Test
    @DisplayName("TC-B01 数据字典：登录页需要，匿名 GET 可读")
    void dictsAnonymousReadable() {
        Response resp = ApiContractSupport.getAnonymous("/api/v1/dicts");

        assertEquals(200, resp.statusCode());
        assertEquals(0, resp.jsonPath().getInt("code"));
        assertTrue(resp.jsonPath().getList("data").size() > 0, "应至少返回一本字典");
    }

    @Test
    @DisplayName("TC-B02 当前用户授权：/rbac/me 返回身份 + 角色 + 权限码")
    void meReturnsAuthorities() {
        Response resp = ApiContractSupport.getWithToken("/api/v1/rbac/me", studentToken);

        assertEquals(0, resp.jsonPath().getInt("code"));
        assertEquals(ApiContractSupport.STUDENT, resp.jsonPath().getString("data.username"));
        assertTrue(
                resp.jsonPath().getList("data.permissions").contains("trial:read"),
                "学生应具备 trial:read，实际：" + resp.jsonPath().getList("data.permissions"));
    }

    @Test
    @DisplayName("TC-B03 试讲列表：分页结构为 {total, records}")
    void trialPageContract() {
        Response resp =
                ApiContractSupport.getWithToken(
                        "/api/v1/trials?pageNum=1&pageSize=10", studentToken);

        assertEquals(200, resp.statusCode());
        assertEquals(0, resp.jsonPath().getInt("code"));
        assertTrue(resp.jsonPath().get("data.total") != null, "分页响应应包含 total");
        assertTrue(resp.jsonPath().getList("data.records") != null, "分页响应应包含 records 数组");
    }

    @Test
    @DisplayName("TC-B04 分页参数越界：pageSize>100 返回 1001 并说明规则")
    void trialPageSizeRejected() {
        Response resp =
                ApiContractSupport.getWithToken(
                        "/api/v1/trials?pageNum=1&pageSize=101", studentToken);

        assertEquals(200, resp.statusCode());
        assertEquals(1001, resp.jsonPath().getInt("code"));
        assertTrue(
                resp.jsonPath().getString("message").contains("分页参数不合法"),
                "实际提示：" + resp.jsonPath().getString("message"));
    }

    @Test
    @DisplayName("TC-B05 垂直越权：学生无 log:read，访问日志接口被 403 拦截")
    void studentCannotReadLogs() {
        Response resp =
                ApiContractSupport.getWithToken("/api/v1/logs?pageNum=1&pageSize=10", studentToken);

        assertEquals(403, resp.statusCode(), "无权限应映射为 HTTP 403");
        assertEquals(1003, resp.jsonPath().getInt("code"));
    }

    @Test
    @DisplayName("TC-B06 越权对照：管理员具备 log:read，日志接口正常返回")
    void adminCanReadLogs() {
        String adminToken =
                ApiContractSupport.login(
                        ApiContractSupport.ADMIN, ApiContractSupport.ADMIN_PASSWORD);

        Response resp =
                ApiContractSupport.getWithToken("/api/v1/logs?pageNum=1&pageSize=10", adminToken);

        assertEquals(200, resp.statusCode());
        assertEquals(0, resp.jsonPath().getInt("code"));
    }

    @Test
    @DisplayName("TC-B07 资源不存在：查看不存在的试讲返回 1004，不泄露内部异常")
    void trialNotFound() {
        Response resp = ApiContractSupport.getWithToken("/api/v1/trials/99999999", studentToken);

        assertEquals(1004, resp.jsonPath().getInt("code"));
    }

    @Test
    @DisplayName("TC-B08 写接口参数校验：提交试讲缺试讲稿返回 1001")
    void submitTrialValidation() {
        Response resp =
                given().baseUri(ApiContractSupport.BASE_URI)
                        .header("Authorization", "Bearer " + studentToken)
                        .contentType(ContentType.JSON)
                        .body(Map.of("taskId", 99999999L))
                        .post("/api/v1/trials");

        assertEquals(1001, resp.jsonPath().getInt("code"));
        assertTrue(
                resp.jsonPath().getString("message").contains("scriptText")
                        || resp.jsonPath().getString("message").contains("试讲稿"),
                "实际提示：" + resp.jsonPath().getString("message"));
    }
}
