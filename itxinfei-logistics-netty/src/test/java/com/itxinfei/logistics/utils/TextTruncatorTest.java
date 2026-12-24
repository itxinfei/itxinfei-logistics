package com.itxinfei.logistics.utils;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * {@link TextTruncator} 单测（R-netty-020：按 code point 截断，不能劈开补充平面字符）。
 */
class TextTruncatorTest {

    @Test
    @DisplayName("ASCII：超长才截断，未超长原样返回")
    void testAscii() {
        assertEquals("abc", TextTruncator.truncate("abcdef", 3));
        assertEquals("abc", TextTruncator.truncate("abc", 3));
        assertEquals("abcd", TextTruncator.truncate("abcd", 10));
    }

    @Test
    @DisplayName("null 安全：返回 null，不抛异常")
    void testNull() {
        assertNull(TextTruncator.truncate(null, 10));
    }

    @Test
    @DisplayName("emoji（代理对）不被劈成半个字符：按 code point 计长")
    void testSurrogatePairNotSplit() {
        // 😀 占 2 个 char 但只有 1 个 code point；旧实现按 char 截会得到半个字符的乱码
        assertEquals("a😀", TextTruncator.truncate("a😀b", 2));
        assertEquals("😀😀", TextTruncator.truncate("😀😀货物", 2));
    }

    @Test
    @DisplayName("maxLength=0 得到空串")
    void testZeroLength() {
        assertEquals("", TextTruncator.truncate("abc", 0));
    }
}
