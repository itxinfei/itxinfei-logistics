package com.itxinfei.logistics.common.config;

import com.itxinfei.logistics.common.feign.FeignResultConverterCustomizer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.openfeign.support.HttpMessageConverterCustomizer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * 统一 Feign 结果解码自动装配单测：Bean 产出与 @ConditionalOnClass 守卫。
 */
@DisplayName("Feign结果解码自动装配")
class FeignResultDecodeAutoConfigurationTest {

    private final FeignResultDecodeAutoConfiguration configuration = new FeignResultDecodeAutoConfiguration();

    @Test
    @DisplayName("feignResultConverterCustomizer() 产出定制器")
    void customizerBean() {
        assertNotNull(configuration.feignResultConverterCustomizer());
    }

    @Test
    @DisplayName("@ConditionalOnClass(HttpMessageConverterCustomizer) 保证未引 openfeign 的服务跳过")
    void conditionalOnClass() {
        var annotation = FeignResultDecodeAutoConfiguration.class
                .getAnnotation(org.springframework.boot.autoconfigure.condition.ConditionalOnClass.class);
        assertNotNull(annotation);
        assertEquals(1, annotation.value().length);
        assertEquals(HttpMessageConverterCustomizer.class, annotation.value()[0]);
    }
}
