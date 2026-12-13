package com.itxinfei.logistics.common.utils;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationContext;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;

/**
 * SpringApplicationContextUtils 单测：静态上下文读取；未注入时为 null（不抛异常）。
 */
@DisplayName("Spring 应用上下文工具")
class SpringApplicationContextUtilsTest {

    @AfterEach
    void cleanup() {
        ReflectionTestUtils.setField(SpringApplicationContextUtils.class, "springContext", null);
    }

    @Test
    @DisplayName("注入后 getApplicationContext 返回同一实例")
    void testGetApplicationContext() {
        ApplicationContext ctx = mock(ApplicationContext.class);
        ReflectionTestUtils.setField(SpringApplicationContextUtils.class, "springContext", ctx);
        assertSame(ctx, SpringApplicationContextUtils.getApplicationContext());
    }

    @Test
    @DisplayName("未注入 → 返回 null")
    void testNotInitialized() {
        ReflectionTestUtils.setField(SpringApplicationContextUtils.class, "springContext", null);
        assertNull(SpringApplicationContextUtils.getApplicationContext());
    }
}
