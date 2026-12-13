package com.itxinfei.logistics.common.feign;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Feign JSON 转换器定制器单测：JSON 转换器被原位包装为 Result 拆包器；已包装过则幂等；
 * 非 JSON / 无 JSON 转换器不动。
 */
@DisplayName("Feign Result 拆包转换器定制")
class FeignResultConverterCustomizerTest {

    private final FeignResultConverterCustomizer customizer = new FeignResultConverterCustomizer();

    private static HttpMessageConverter<?> converterWith(MediaType... mediaTypes) {
        @SuppressWarnings("unchecked")
        HttpMessageConverter<Object> converter = mock(HttpMessageConverter.class);
        when(converter.getSupportedMediaTypes()).thenReturn(List.of(mediaTypes));
        return converter;
    }

    @Test
    @DisplayName("JSON 转换器 → 原位替换为 ResultUnwrapHttpMessageConverter")
    void testWrapJsonConverter() {
        HttpMessageConverter<?> json = converterWith(MediaType.APPLICATION_JSON);
        List<HttpMessageConverter<?>> converters = new ArrayList<>(List.of(json));

        customizer.accept(converters);

        assertTrue(converters.get(0) instanceof ResultUnwrapHttpMessageConverter,
                "第一个 JSON 转换器应被包装");
    }

    @Test
    @DisplayName("application/vnd.x+json 也识别为 JSON")
    void testWrapVendorJson() {
        HttpMessageConverter<?> vendorJson = converterWith(MediaType.parseMediaType("application/vnd.api+json"));
        List<HttpMessageConverter<?>> converters = new ArrayList<>(List.of(vendorJson));

        customizer.accept(converters);

        assertTrue(converters.get(0) instanceof ResultUnwrapHttpMessageConverter);
    }

    @Test
    @DisplayName("已存在拆包转换器 → 幂等跳过，不二次包装")
    void testIdempotentWhenAlreadyWrapped() {
        HttpMessageConverter<?> json = converterWith(MediaType.APPLICATION_JSON);
        ResultUnwrapHttpMessageConverter wrapped = new ResultUnwrapHttpMessageConverter(json);
        List<HttpMessageConverter<?>> converters = new ArrayList<>(List.of(wrapped));

        customizer.accept(converters);

        assertSame(wrapped, converters.get(0));
    }

    @Test
    @DisplayName("无 JSON 转换器 → 列表原样不动")
    void testNoJsonConverterUntouched() {
        HttpMessageConverter<?> text = converterWith(MediaType.TEXT_PLAIN);
        List<HttpMessageConverter<?>> converters = new ArrayList<>(List.of(text));

        customizer.accept(converters);

        assertSame(text, converters.get(0));
        assertFalse(converters.get(0) instanceof ResultUnwrapHttpMessageConverter);
    }
}
