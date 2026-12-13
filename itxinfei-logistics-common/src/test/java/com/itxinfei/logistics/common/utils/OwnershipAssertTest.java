package com.itxinfei.logistics.common.utils;

import com.itxinfei.logistics.common.exception.XfException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 资源归属校验单测：一致放行返回 null；任一侧为空或不一致均 403；assertEquals 抛 XfException(403)。
 */
@DisplayName("资源归属校验")
class OwnershipAssertTest {

    @Test
    @DisplayName("归属一致 → checkEquals 返回 null，assertEquals 不抛")
    void testOwnerMatch() throws Exception {
        assertNull(OwnershipAssert.checkEquals("u1", "u1", "无权"));
        OwnershipAssert.assertEquals("u1", "u1", "无权");
    }

    @Test
    @DisplayName("归属不一致 → code=403 的 Result")
    void testOwnerMismatch() {
        var result = OwnershipAssert.checkEquals("u1", "u2", "只能查看自己的订单");
        assertEquals(Integer.valueOf(OwnershipAssert.FORBIDDEN), result.get("code"));
        assertEquals("只能查看自己的订单", result.get("msg"));
    }

    @Test
    @DisplayName("当前用户为空 / 资源无归属人 → 一律拒绝（deny-by-default）")
    void testDenyByDefault() {
        assertEquals(Integer.valueOf(403), OwnershipAssert.checkEquals("u1", null, "m").get("code"));
        assertEquals(Integer.valueOf(403), OwnershipAssert.checkEquals(null, "u1", "m").get("code"));
        assertEquals(Integer.valueOf(403), OwnershipAssert.checkEquals(null, null, "m").get("code"));
    }

    @Test
    @DisplayName("assertEquals 不匹配 → XfException(code=403)")
    void testAssertThrows() {
        XfException ex = assertThrows(XfException.class,
                () -> OwnershipAssert.assertEquals("u1", "u2", "越权"));
        assertEquals(403, ex.getCode());
    }
}
