package com.itxinfei.logistics.common.utils;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 字符串工具单测：左右补位、整数判定（锁定现有正则口径）。
 */
@DisplayName("字符串工具")
class StringGeniusTest {

    @Test
    @DisplayName("padLeft 右侧补位；长度不足才补，否则原样")
    void testPadLeft() {
        assertEquals("ab000", StringGenius.padLeft("ab", 5, '0'));
        assertEquals("中**", StringGenius.padLeft("中", 3, '*'));
        assertEquals("abc", StringGenius.padLeft("abc", 2, '0'));
        assertEquals("", StringGenius.padLeft("", 0, '0'));
    }

    @Test
    @DisplayName("padRight 左侧补位；长度不足才补，否则原样")
    void testPadRight() {
        assertEquals("000ab", StringGenius.padRight("ab", 5, '0'));
        assertEquals("**中", StringGenius.padRight("中", 3, '*'));
        assertEquals("abc", StringGenius.padRight("abc", 3, '0'));
    }

    @Test
    @DisplayName("isInteger：含符号整数 true；空/空白/小数/字母 false")
    void testIsInteger() {
        assertTrue(StringGenius.isInteger("123"));
        assertTrue(StringGenius.isInteger("-5"));
        assertTrue(StringGenius.isInteger("+5"));
        assertFalse(StringGenius.isInteger(""));
        assertFalse(StringGenius.isInteger("   "));
        assertFalse(StringGenius.isInteger(null));
        assertFalse(StringGenius.isInteger("1.5"));
        assertFalse(StringGenius.isInteger("12a"));
    }

    @Test
    @DisplayName("isInteger：孤立正负号按现有正则判 true（锁定现状）")
    void testIsIntegerBareSign() {
        // 正则 ^[-\+]?[\d]*$ 允许符号后 0 位数字，故 "-" / "+" 也匹配
        assertTrue(StringGenius.isInteger("-"));
        assertTrue(StringGenius.isInteger("+"));
    }
}
