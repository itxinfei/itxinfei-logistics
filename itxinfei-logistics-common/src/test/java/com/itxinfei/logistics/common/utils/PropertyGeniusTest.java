package com.itxinfei.logistics.common.utils;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationContext;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 属性访问封装单测：key→字段名转换（纯静态）、按数据源顺序取键、取值依赖已扫描、正则聚合数据源。
 */
@DisplayName("属性访问封装")
class PropertyGeniusTest {

    @Test
    @DisplayName("keyToFieldName：去前缀取末段；短横线转小驼峰")
    void testKeyToFieldName() {
        // 先按 "." 取末段，再对该末段做短横线转小驼峰
        assertEquals("url", PropertyGenius.keyToFieldName("spring.datasource.url"));
        assertEquals("name", PropertyGenius.keyToFieldName("my-app.name"));
        assertEquals("bCD", PropertyGenius.keyToFieldName("a.b-c-d"));
        assertEquals("name", PropertyGenius.keyToFieldName("name"));
        assertNull(PropertyGenius.keyToFieldName(null));
        assertEquals("", PropertyGenius.keyToFieldName(""));
    }

    private PropertyGenius wired(ApplicationContext ctx) {
        PropertyGenius pg = new PropertyGenius();
        ReflectionTestUtils.setField(pg, "applicationContext", ctx);
        return pg;
    }

    private ApplicationContext contextWith(MockEnvironment env) {
        ApplicationContext ctx = mock(ApplicationContext.class);
        when(ctx.getEnvironment()).thenReturn(env);
        return ctx;
    }

    @Test
    @DisplayName("getKeyList 收集所有 MapPropertySource 的键")
    void testGetKeyList() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("spring.datasource.url", "jdbc:mysql://x")
                .withProperty("app.name", "demo");
        PropertyGenius pg = wired(contextWith(env));

        List<String> keys = pg.getKeyList();
        assertTrue(keys.contains("spring.datasource.url"));
        assertTrue(keys.contains("app.name"));
    }

    @Test
    @DisplayName("getKeyValue 需先 getKeyList 扫描；命中返回值，未登记 null")
    void testGetKeyValueAfterScan() {
        MockEnvironment env = new MockEnvironment().withProperty("app.name", "demo");
        PropertyGenius pg = wired(contextWith(env));

        pg.getKeyList();
        assertEquals("demo", pg.getKeyValue("app.name"));
        assertNull(pg.getKeyValue("not.exist"));
    }

    @Test
    @DisplayName("getPropertySourceMap 按正则聚合并以匹配片段为键")
    void testGetPropertySourceMap() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("spring.datasource.url", "jdbc:mysql://x")
                .withProperty("spring.jpa.show-sql", "true");
        PropertyGenius pg = wired(contextWith(env));

        var map = pg.getPropertySourceMap("datasource\\..*");
        assertFalse(map.isEmpty());
        assertTrue(map.containsKey("datasource.url"));
    }
}
