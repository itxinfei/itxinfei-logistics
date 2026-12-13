package com.itxinfei.logistics.common.exception;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 自定义异常单测：四个构造器的 msg/code/cause 语义。
 */
@DisplayName("自定义异常")
class XfExceptionTest {

    @Test
    @DisplayName("仅 msg：code 默认 500，message 同步")
    void msgOnlyConstructor() {
        XfException e = new XfException("订单不存在");
        assertEquals("订单不存在", e.getMsg());
        assertEquals("订单不存在", e.getMessage());
        assertEquals(500, e.getCode());
        assertNull(e.getCause());
    }

    @Test
    @DisplayName("msg + cause：保留 cause，code 默认 500")
    void msgAndCauseConstructor() {
        RuntimeException cause = new RuntimeException("root");
        XfException e = new XfException("包装失败", cause);
        assertEquals("包装失败", e.getMsg());
        assertSame(cause, e.getCause());
        assertEquals(500, e.getCode());
    }

    @Test
    @DisplayName("msg + code：覆盖默认 code")
    void msgAndCodeConstructor() {
        XfException e = new XfException("无权限", 403);
        assertEquals(403, e.getCode());
        assertEquals("无权限", e.getMsg());
        assertNull(e.getCause());
    }

    @Test
    @DisplayName("msg + code + cause：三字段齐全")
    void fullConstructor() {
        IllegalStateException cause = new IllegalStateException("state");
        XfException e = new XfException("参数非法", 400, cause);
        assertEquals(400, e.getCode());
        assertEquals("参数非法", e.getMsg());
        assertSame(cause, e.getCause());
        assertTrue(e instanceof RuntimeException);
    }
}
