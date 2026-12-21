package com.example.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.common.BizException;
import com.example.common.cache.HotCacheProperties;
import com.example.common.cache.HotDataCache;
import com.example.common.cache.InMemoryCacheStore;
import com.example.common.storage.StorageService;
import com.example.module.dict.dto.DictItemVO;
import com.example.module.dict.service.DictService;
import com.example.module.resource.dto.QuestionBankSaveRequest;
import com.example.module.resource.mapper.QuestionBankMapper;
import com.example.module.resource.mapper.ResourceMapper;
import com.example.module.resource.service.impl.ResourceServiceImpl;
import com.example.module.user.dto.RegisterRequest;
import com.example.module.user.dto.UserCreateRequest;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

/**
 * 安全报告 8.10 n) 的回归测试：ZAP 认证态主动扫描报出的两条「SQL 注入」告警已复核为误报。
 *
 * <p>误报的成因是「不同 payload 触发不同校验文案 / 字典提示」，被 ZAP 误判为布尔注入导致的响应差异。 这里用单测固定住真正的防御链：
 *
 * <ol>
 *   <li>{@code POST /api/v1/users}：{@code phone} 由 Bean Validation 正则先拦截，注入 payload 永远到不了持久层；
 *   <li>{@code POST /api/v1/question-bank}：{@code type} 由数据字典白名单校验（{@code question_type}）拦截， 且
 *       MyBatis-Plus 全部使用参数绑定，不拼接 SQL。
 * </ol>
 *
 * <p>测试用 JDK 动态代理构造最小桩，不依赖 Mockito（本机 JDK 24 下 Mockito inline mock maker 的已知环境限制）。
 */
class InputValidationRegressionTest {

    private static ValidatorFactory factory;

    private static Validator validator;

    @BeforeAll
    static void setUp() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        factory.close();
    }

    @Test
    @DisplayName("用户创建：phone 注入 payload 被 Bean Validation 拦截（ZAP SQLi 误报回归）")
    void phoneInjectionPayloadRejectedByBeanValidation() {
        UserCreateRequest request = new UserCreateRequest();
        request.setUsername("student01");
        request.setRealName("张三");
        request.setPassword("StrongPass123");
        request.setPhone("9999999999\" AND \"1\"=\"1\" --");

        boolean rejected =
                validator.validate(request).stream()
                        .anyMatch(
                                violation ->
                                        "phone".equals(violation.getPropertyPath().toString())
                                                && "请输入正确的手机号".equals(violation.getMessage()));

        assertTrue(rejected, "phone 注入 payload 必须被手机号正则拦截");
    }

    @Test
    @DisplayName("注册请求：不填图形验证码可通过校验（图形验证码只在发送短信/邮箱验证码时校验）")
    void registerRequestWithoutCaptchaPassesValidation() {
        RegisterRequest request = new RegisterRequest();
        request.setUsername("new_student_01");
        request.setRealName("李四");
        request.setPassword("StrongPass123");
        request.setConfirmPassword("StrongPass123");
        request.setPhone("13800138000");
        request.setSmsCode("123456");

        assertTrue(
                validator.validate(request).isEmpty(),
                "注册提交不应再要求 captchaId / captchaCode，否则同一流程会被迫重复填写图形验证码");
    }

    @Test
    @DisplayName("题库创建：type 注入 payload 被数据字典白名单拦截且不触库（ZAP SQLi 误报回归）")
    void questionTypeInjectionPayloadRejectedByDictionaryValidation() {
        AtomicInteger inserts = new AtomicInteger();
        QuestionBankMapper questionBankMapper = questionBankMapper(inserts);
        ResourceServiceImpl service =
                new ResourceServiceImpl(
                        unusedProxy(ResourceMapper.class),
                        questionBankMapper,
                        dictService(),
                        new ObjectMapper(),
                        unusedProxy(StorageService.class),
                        hotDataCache(),
                        event -> {});

        QuestionBankSaveRequest request = validQuestionRequest();
        request.setType("TRIAL' OR '1'='1");

        BizException error =
                assertThrows(BizException.class, () -> service.createQuestion(request));

        assertTrue(error.getMessage().contains("题目类型取值不合法"), error.getMessage());
        assertEquals(0, inserts.get(), "非法 type 不应进入持久层");
    }

    @Test
    @DisplayName("题库创建：字典内的合法 type 可正常进入持久层")
    void questionTypeInsideDictionaryPassesValidation() {
        AtomicInteger inserts = new AtomicInteger();
        QuestionBankMapper questionBankMapper = questionBankMapper(inserts);
        ResourceServiceImpl service =
                new ResourceServiceImpl(
                        unusedProxy(ResourceMapper.class),
                        questionBankMapper,
                        dictService(),
                        new ObjectMapper(),
                        unusedProxy(StorageService.class),
                        hotDataCache(),
                        event -> {});

        service.createQuestion(validQuestionRequest());

        assertEquals(1, inserts.get(), "合法 type 应调用一次 insert");
    }

    private static HotDataCache hotDataCache() {
        return new HotDataCache(
                new InMemoryCacheStore(), new ObjectMapper(), new HotCacheProperties());
    }

    private static QuestionBankSaveRequest validQuestionRequest() {
        QuestionBankSaveRequest request = new QuestionBankSaveRequest();
        request.setSubject("math");
        request.setStage("primary");
        request.setType("TRIAL");
        request.setContent("同学们好，今天学习分数的意义。");
        return request;
    }

    private static DictService dictService() {
        return (DictService)
                Proxy.newProxyInstance(
                        DictService.class.getClassLoader(),
                        new Class<?>[] {DictService.class},
                        (proxy, method, args) -> {
                            if ("listItems".equals(method.getName())) {
                                return switch ((String) args[0]) {
                                    case "subject" ->
                                            List.of(DictItemVO.builder().value("math").build());
                                    case "stage" ->
                                            List.of(DictItemVO.builder().value("primary").build());
                                    case "question_type" ->
                                            List.of(DictItemVO.builder().value("TRIAL").build());
                                    default -> List.of();
                                };
                            }
                            throw new UnsupportedOperationException(
                                    "unexpected DictService call: " + method.getName());
                        });
    }

    private static QuestionBankMapper questionBankMapper(AtomicInteger inserts) {
        return (QuestionBankMapper)
                Proxy.newProxyInstance(
                        QuestionBankMapper.class.getClassLoader(),
                        new Class<?>[] {QuestionBankMapper.class},
                        (proxy, method, args) -> {
                            if ("insert".equals(method.getName())) {
                                inserts.incrementAndGet();
                                return 1;
                            }
                            if (method.getDeclaringClass() == Object.class) {
                                return defaultObjectMethod(proxy, method.getName(), args);
                            }
                            throw new UnsupportedOperationException(
                                    "unexpected QuestionBankMapper call: " + method.getName());
                        });
    }

    private static <T> T unusedProxy(Class<T> type) {
        return type.cast(
                Proxy.newProxyInstance(
                        type.getClassLoader(),
                        new Class<?>[] {type},
                        (proxy, method, args) -> {
                            if (method.getDeclaringClass() == Object.class) {
                                return defaultObjectMethod(proxy, method.getName(), args);
                            }
                            throw new UnsupportedOperationException(
                                    "unexpected call: "
                                            + type.getSimpleName()
                                            + "."
                                            + method.getName());
                        }));
    }

    private static Object defaultObjectMethod(Object proxy, String name, Object[] args) {
        return switch (name) {
            case "toString" -> "test-proxy";
            case "hashCode" -> System.identityHashCode(proxy);
            case "equals" -> proxy == (args == null ? null : args[0]);
            default -> null;
        };
    }
}
