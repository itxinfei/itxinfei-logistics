package com.itxinfei.logistics.common.utils;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationContext;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * SpringContextUtils 单测：未注入容器时各方法抛 IllegalStateException；注入后委托到 ApplicationContext。
 * applicationContext 为静态字段，跨用例需显式复位。
 */
@DisplayName("Spring Context 工具类")
class SpringContextUtilsTest {

    private ApplicationContext context;

    @BeforeEach
    void resetContext() {
        ReflectionTestUtils.setField(SpringContextUtils.class, "applicationContext", null);
        context = mock(ApplicationContext.class);
    }

    @AfterEach
    void cleanup() {
        ReflectionTestUtils.setField(SpringContextUtils.class, "applicationContext", null);
    }

    @Test
    @DisplayName("未初始化容器 → 六个入口均抛 IllegalStateException")
    void testUninitializedThrows() {
        assertThrows(IllegalStateException.class, () -> SpringContextUtils.getBean("demo"));
        assertThrows(IllegalStateException.class, () -> SpringContextUtils.getBean(String.class));
        assertThrows(IllegalStateException.class, () -> SpringContextUtils.getBean("demo", String.class));
        assertThrows(IllegalStateException.class, () -> SpringContextUtils.containsBean("demo"));
        assertThrows(IllegalStateException.class, () -> SpringContextUtils.isSingleton("demo"));
        assertThrows(IllegalStateException.class, () -> SpringContextUtils.getType("demo"));
    }

    @Test
    @DisplayName("注入容器后 getBean/containsBean/isSingleton/getType 正常委托")
    void testDelegatesToContext() {
        Object bean = new Object();
        when(context.getBean("demo")).thenReturn(bean);
        when(context.containsBean("demo")).thenReturn(true);
        when(context.isSingleton("demo")).thenReturn(false);
        when(context.getType("demo")).thenReturn((Class) Object.class);

        new SpringContextUtils().setApplicationContext(context);

        assertSame(bean, SpringContextUtils.getBean("demo"));
        assertTrue(SpringContextUtils.containsBean("demo"));
        assertFalse(SpringContextUtils.isSingleton("demo"));
        assertEquals(Object.class, SpringContextUtils.getType("demo"));
        verify(context).getBean("demo");
    }

    @Test
    @DisplayName("getBean(Class) 与 getBean(name, type) 重载委托正确")
    void testTypedGetBean() {
        when(context.getBean(String.class)).thenReturn("hello");
        when(context.getBean("name", Integer.class)).thenReturn(42);

        new SpringContextUtils().setApplicationContext(context);

        assertEquals("hello", SpringContextUtils.getBean(String.class));
        assertEquals(42, SpringContextUtils.getBean("name", Integer.class));
    }
}
