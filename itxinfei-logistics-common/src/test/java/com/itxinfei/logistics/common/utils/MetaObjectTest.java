package com.itxinfei.logistics.common.utils;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 元对象单测：null 目标拒绝、父子类字段收集（子类优先）、取值/赋值/未知字段异常。
 */
@DisplayName("元对象")
class MetaObjectTest {

    static class Parent {
        private String name = "p";
        private int age = 40;
    }

    static class Child extends Parent {
        private String name = "c";
        private int score = 90;
    }

    @Test
    @DisplayName("target 为 null 直接 NullPointerException")
    void testNullTarget() {
        NullPointerException ex = assertThrows(NullPointerException.class, () -> new MetaObject<>(null));
        assertTrue(ex.getMessage().contains("target不能为空"));
    }

    @Test
    @DisplayName("字段收集包含本类与父类；子类同名字段优先")
    void testFieldCollectionAndOverride() throws Exception {
        MetaObject<Child> mo = new MetaObject<>(new Child());

        assertTrue(mo.containsField("name"));
        assertTrue(mo.containsField("age"));
        assertTrue(mo.containsField("score"));
        assertFalse(mo.containsField("ghost"));

        assertEquals("c", mo.getFieldValue("name"));
        assertEquals(40, mo.getFieldValue("age"));
        assertEquals(90, mo.getFieldValue("score"));
    }

    @Test
    @DisplayName("getFieldValue/setFieldValue 未知字段抛 IllegalAccessException；setFieldValue 链式返回自身")
    void testUnknownFieldAndSetChain() throws Exception {
        MetaObject<Child> mo = new MetaObject<>(new Child());

        assertThrows(IllegalAccessException.class, () -> mo.getFieldValue("ghost"));
        assertThrows(IllegalAccessException.class, () -> mo.setFieldValue("ghost", 1));

        MetaObject<Child> returned = mo.setFieldValue("score", 100);
        assertSame(mo, returned);
        assertEquals(100, mo.getFieldValue("score"));
    }

    @Test
    @DisplayName("getDeclaredField(null) 返回空 Map；getTarget 返回原对象")
    void testStaticHelpers() {
        assertTrue(MetaObject.getDeclaredField(null).isEmpty());
        Child target = new Child();
        assertSame(target, new MetaObject<>(target).getTarget());
    }
}
