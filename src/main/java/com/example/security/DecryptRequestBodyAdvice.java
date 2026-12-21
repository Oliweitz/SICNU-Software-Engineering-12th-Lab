package com.example.security;

import com.example.common.BizException;
import com.example.common.ResultCode;
import com.example.config.crypto.ParamCrypto;
import java.lang.reflect.Field;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.RequestBodyAdviceAdapter;

/**
 * 自定义注解 {@link DecryptField} 的请求体解密器：在请求体反序列化完成后、Controller 方法 Bean Validation
 * 校验之前执行，实现「自定义注解对接口参数解密后校验」。
 */
@ControllerAdvice
@RequiredArgsConstructor
public class DecryptRequestBodyAdvice extends RequestBodyAdviceAdapter {

    private final ParamCrypto paramCrypto;

    @Override
    public boolean supports(
            MethodParameter methodParameter,
            Type targetType,
            Class<? extends HttpMessageConverter<?>> converterType) {
        return paramCrypto.isEnabled()
                && targetType instanceof Class<?> clazz
                && !decryptFields(clazz).isEmpty();
    }

    @Override
    public Object afterBodyRead(
            Object body,
            HttpInputMessage inputMessage,
            MethodParameter parameter,
            Type targetType,
            Class<? extends HttpMessageConverter<?>> converterType) {
        if (body == null) {
            return null;
        }
        for (Field field : decryptFields(body.getClass())) {
            try {
                field.setAccessible(true);
                Object raw = field.get(body);
                if (raw instanceof String text && StringUtils.hasText(text)) {
                    field.set(body, paramCrypto.decryptIfEncrypted(text));
                }
            } catch (IllegalAccessException e) {
                throw new BizException(ResultCode.BAD_REQUEST, "加密参数解密失败");
            }
        }
        return body;
    }

    private static List<Field> decryptFields(Class<?> type) {
        List<Field> fields = new ArrayList<>();
        for (Class<?> current = type;
                current != null && current != Object.class;
                current = current.getSuperclass()) {
            for (Field field : current.getDeclaredFields()) {
                if (field.isAnnotationPresent(DecryptField.class)) {
                    fields.add(field);
                }
            }
        }
        return fields;
    }
}
