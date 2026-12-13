package com.itxinfei.logistics.common.exception;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BizException 单测：统一 code=400，validFail 工厂等价。
 */
@DisplayName("业务校验异常")
class BizExceptionTest {

    @Test
    @DisplayName("构造固定 code=400，msg 与 cause 保留")
    void testConstructors() {
        BizException ex = new BizException("参数不合法");
        assertEquals(400, ex.getCode());
        assertEquals("参数不合法", ex.getMsg());

        IllegalStateException cause = new IllegalStateException("root");
        BizException withCause = new BizException("包装失败", cause);
        assertEquals(400, withCause.getCode());
        assertSame(cause, withCause.getCause());
    }

    @Test
    @DisplayName("validFail 工厂等价于单参构造")
    void testValidFailFactory() {
        BizException ex = BizException.validFail("校验不过");
        assertEquals(400, ex.getCode());
        assertEquals("校验不过", ex.getMsg());
        assertTrue(ex instanceof XfException);
    }
}
