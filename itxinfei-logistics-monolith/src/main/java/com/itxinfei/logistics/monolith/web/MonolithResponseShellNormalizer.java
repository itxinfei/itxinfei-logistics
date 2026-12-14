package com.itxinfei.logistics.monolith.web;

import org.springframework.core.MethodParameter;
import org.springframework.core.Ordered;
import org.springframework.core.io.Resource;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.http.converter.ByteArrayHttpMessageConverter;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.ResourceHttpMessageConverter;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;

/**
 * 单体响应壳归一化（装配层修复，不改动任何微服务文件）。
 *
 * <p>问题：itxinfei-logistics-web-manager 的 {@code GlobalResponseAdvice} 用
 * 「body 是 Map 且含 code」判定响应壳。微服务版各进程只加载本模块 classpath 的 advice，
 * auth 等服务的控制器直接返回 {@code R<T>}（POJO，不是 Map），天然是单层壳；
 * 单体把所有模块合并进一个容器后，该 advice 对全部控制器生效，{@code R<T>} 被判为
 * 「裸对象」再包一层，产生 {@code {code:0,data:{code:0,data:{...}}}} 双层壳，
 * 前端请求拦截器只剥一层 → 取不到 token / 列表 data 变成壳对象，页面报错。
 *
 * <p>修法：本 advice 以最高优先级先于 {@code GlobalResponseAdvice} 执行，把已经是
 * 响应壳的 body（Map 含 code，或声明了 code 字段的 POJO）原地转成 Map，
 * 使后续 advice 走「原样透传」分支，最终对外仍是单层壳。
 * 裸 VO / PageResponse 等不含 code 的 body 不做处理，包装行为与微服务版一致。
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class MonolithResponseShellNormalizer implements ResponseBodyAdvice<Object> {

    /** 必须注入 Jackson 3 的容器 JsonMapper（含时间契约）：Jackson 2 的 convertValue 会把 LocalDateTime 输出成数组 */
    private final JsonMapper jsonMapper;

    public MonolithResponseShellNormalizer(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    @Override
    public boolean supports(MethodParameter returnType,
                            Class<? extends HttpMessageConverter<?>> converterType) {
        return !StringHttpMessageConverter.class.isAssignableFrom(converterType)
                && !ByteArrayHttpMessageConverter.class.isAssignableFrom(converterType)
                && !ResourceHttpMessageConverter.class.isAssignableFrom(converterType);
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType selectedContentType,
                                  Class<? extends HttpMessageConverter<?>> selectedConverterType,
                                  org.springframework.http.server.ServerHttpRequest request,
                                  org.springframework.http.server.ServerHttpResponse response) {
        if (body == null || isPlainPayload(body)) {
            return body;
        }
        if (body instanceof Map<?, ?> map && map.containsKey("code")) {
            return body;
        }
        // R<T> 等 POJO 响应壳：声明了 code 字段即视为已包装，转 Map 让后续 advice 透传
        try {
            body.getClass().getDeclaredField("code");
            return jsonMapper.convertValue(body, new TypeReference<Map<String, Object>>() {
            });
        } catch (NoSuchFieldException e) {
            return body;
        }
    }

    /** String / byte[] / Resource 等非 JSON 载体不参与（supports 已挡住转换器，这里兜底） */
    private boolean isPlainPayload(Object body) {
        return body instanceof String || body instanceof byte[] || body instanceof Resource;
    }
}
