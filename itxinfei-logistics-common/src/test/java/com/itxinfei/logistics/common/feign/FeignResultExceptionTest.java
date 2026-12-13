package com.itxinfei.logistics.common.feign;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * FeignResultException 单测：携带下游 Result 的 code 与 message。
 */
@DisplayName("Feign 拆包异常")
class FeignResultExceptionTest {

    @Test
    @DisplayName("code 与 message 保留")
    void testFields() {
        FeignResultException ex = new FeignResultException(4001, "校验失败");
        assertEquals(Integer.valueOf(4001), ex.getCode());
        assertEquals("校验失败", ex.getMessage());
    }

    @Test
    @DisplayName("code 可为 null（非 Result 壳失败场景）")
    void testNullCode() {
        FeignResultException ex = new FeignResultException(null, "连接超时");
        assertNull(ex.getCode());
        assertEquals("连接超时", ex.getMessage());
    }
}
