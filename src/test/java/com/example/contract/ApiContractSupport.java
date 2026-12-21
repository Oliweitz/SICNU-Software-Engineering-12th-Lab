package com.example.contract;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.restassured.http.ContentType;
import io.restassured.response.Response;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Assumptions;

/**
 * 接口契约测试公共支撑（REST Assured 黑盒调用）
 *
 * <p>设计取舍：契约测试面向「已启动的真实服务」而非进程内 Mock，原因是本项目在 JDK 23+ 上无法初始化 Mockito（见 {@link
 * com.example.ApplicationSmokeTest} 注释），而 {@code @SpringBootTest(webEnvironment = RANDOM_PORT)}
 * 会把完整应用（含 MySQL / Redis 客户端）拖进单元测试。因此这里用真实 HTTP 校验统一响应体契约，服务未启动时整类跳过，保证 {@code mvn test} 在无环境的 CI
 * 上仍是绿的。
 *
 * <p>运行前提：后端以 dev profile 启动（{@code auth.captcha.expose-in-response=true} 才能自动取到验证码明文）。
 */
final class ApiContractSupport {

    /** 被测服务地址，可通过 -Dapi.base-uri 覆盖 */
    static final String BASE_URI = System.getProperty("api.base-uri", "http://localhost:8080");

    static final String STUDENT = "student";

    static final String STUDENT_PASSWORD = "student123";

    static final String ADMIN = "admin";

    static final String ADMIN_PASSWORD = "admin123";

    private ApiContractSupport() {}

    /** 探测服务是否可用：不可用则跳过整类用例 */
    static void assumeServerUp() {
        boolean up;
        try {
            Response response = given().baseUri(BASE_URI).get("/api/v1/auth/captcha");
            up = response.statusCode() == 200 && response.jsonPath().getInt("code") == 0;
        } catch (Exception e) {
            // 连接被拒时 REST Assured 抛出的是包装后的 IOException 子类，必须按 Exception 捕获；
            // 否则 @BeforeAll 会直接报错而不是跳过（CI 无后端时会误红）
            up = false;
        }
        Assumptions.assumeTrue(
                up,
                "后端未启动（"
                        + BASE_URI
                        + "），跳过接口契约测试；请先 java -jar target/*.jar"
                        + " --spring.profiles.active=dev");
    }

    /** 取一张图形验证码，返回 [captchaId, 明文验证码] */
    static String[] fetchCaptcha() {
        Response response = given().baseUri(BASE_URI).get("/api/v1/auth/captcha");
        assertEquals(200, response.statusCode(), "验证码接口 HTTP 状态应为 200");
        assertEquals(0, response.jsonPath().getInt("code"), "验证码接口业务码应为 0");
        String captchaId = response.jsonPath().getString("data.captchaId");
        String debugCode = response.jsonPath().getString("data.debugCode");
        Assumptions.assumeTrue(
                debugCode != null && !debugCode.isBlank(),
                "服务未开启 auth.captcha.expose-in-response，无法在测试中自动通过验证码");
        return new String[] {captchaId, debugCode};
    }

    /** 账号密码登录，返回 Bearer 令牌；登录失败直接失败 */
    static String login(String username, String password) {
        String[] captcha = fetchCaptcha();
        Response response = postLogin(username, password, captcha[0], captcha[1]);
        assertEquals(0, response.jsonPath().getInt("code"), "登录应成功，响应：" + response.asString());
        String token = response.jsonPath().getString("data.token");
        assertEquals(false, token == null || token.isBlank(), "登录响应应携带令牌");
        return token;
    }

    /** 原样提交登录请求，便于断言失败分支 */
    static Response postLogin(
            String username, String password, String captchaId, String captchaCode) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("username", username);
        body.put("password", password);
        body.put("captchaId", captchaId);
        body.put("captchaCode", captchaCode);
        return given().baseUri(BASE_URI)
                .contentType(ContentType.JSON)
                .body(body)
                .post("/api/v1/auth/login");
    }

    /** 带令牌的 GET */
    static Response getWithToken(String path, String token) {
        return given().baseUri(BASE_URI).header("Authorization", "Bearer " + token).get(path);
    }

    /** 匿名 GET */
    static Response getAnonymous(String path) {
        return given().baseUri(BASE_URI).get(path);
    }
}
