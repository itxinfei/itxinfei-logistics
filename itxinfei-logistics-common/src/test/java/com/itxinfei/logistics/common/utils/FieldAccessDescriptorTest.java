package com.itxinfei.logistics.common.utils;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 字段路径描述符单测（ObjectAccessUtils 的解析层）。
 * 锁死三类语法：普通字段链、数组下标、可选访问（?），以及路径拼接结果。
 */
class FieldAccessDescriptorTest {

    @Test
    void 普通字段链_逐段解析并拼出完整路径() {
        FieldAccessDescriptor d = FieldAccessDescriptor.parse("address.city");
        assertEquals("address", d.getCurrentField());
        assertFalse(d.accessArray());
        assertEquals("address", d.getCurrentPath());
        assertTrue(d.hasNext());

        FieldAccessDescriptor next = d.getNextFieldAccessDescriptor();
        assertNotNull(next);
        assertEquals("city", next.getCurrentField());
        assertEquals("address.city", next.getCurrentPath(), "子节点路径应带前缀");
    }

    @Test
    void 数组下标段_accessArray为真且路径用方括号() {
        FieldAccessDescriptor d = FieldAccessDescriptor.parse("detailList[0].name");
        assertEquals("detailList", d.getCurrentField());
        assertTrue(d.accessArray() == false, "第一段不是下标");

        FieldAccessDescriptor idx = d.getNextFieldAccessDescriptor();
        assertNotNull(idx);
        assertTrue(idx.accessArray(), "[0] 段应为数组访问");
        assertEquals(0, idx.getCurrentIndex());
        assertEquals("detailList[0]", idx.getCurrentPath(), "子节点路径应带父前缀");

        assertEquals("detailList[0].name",
                idx.getNextFieldAccessDescriptor().getCurrentPath());
    }

    @Test
    void 可选访问符_标记isOptionalAccess() {
        FieldAccessDescriptor d = FieldAccessDescriptor.parse("data.address?.city");
        assertEquals("data", d.getCurrentField());
        FieldAccessDescriptor address = d.getNextFieldAccessDescriptor();
        assertNotNull(address);
        assertEquals("address", address.getCurrentField());
        FieldAccessDescriptor optionalCity = address.getNextFieldAccessDescriptor();
        assertNotNull(optionalCity);
        assertTrue(optionalCity.isOptionalAccess(), "? 后缀应让该段成为可选访问");
        assertEquals("city", optionalCity.getCurrentField());
    }

    @Test
    void 顶层下标路径() {
        FieldAccessDescriptor d = FieldAccessDescriptor.parse("[0].text");
        assertTrue(d.accessArray());
        assertEquals(0, d.getCurrentIndex());
        assertEquals("text", d.getNextFieldAccessDescriptor().getCurrentField());
    }

    @Test
    void 问号开头下标() {
        FieldAccessDescriptor d = FieldAccessDescriptor.parse("?0.text");
        assertTrue(d.isOptionalAccess());
        assertTrue(d.accessArray());
        assertEquals("text", d.getNextFieldAccessDescriptor().getCurrentField());
    }

    @Test
    void parse缓存_同一路径返回同一实例() {
        FieldAccessDescriptor a = FieldAccessDescriptor.parse("cached.path");
        FieldAccessDescriptor b = FieldAccessDescriptor.parse("cached.path");
        assertSame(a, b);
        assertSame(a.getNextFieldAccessDescriptor(), b.getNextFieldAccessDescriptor());
    }

    @Test
    void nextPath_返回下一段的字段名或下标() {
        FieldAccessDescriptor d = FieldAccessDescriptor.parse("a.b[2]");
        assertEquals("b", d.nextPath());
        assertEquals("[2]", d.getNextFieldAccessDescriptor().nextPath());
        assertEquals("", d.getNextFieldAccessDescriptor()
                .getNextFieldAccessDescriptor().nextPath(), "末段无下一跳");
    }
}
