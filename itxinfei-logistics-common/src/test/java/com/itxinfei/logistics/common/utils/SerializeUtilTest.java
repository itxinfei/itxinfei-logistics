package com.itxinfei.logistics.common.utils;

import com.itxinfei.logistics.common.exception.XfException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Java 原生序列化工具单测：null/空短路、可序列化对象往返一致、非法输入转 XfException。
 */
@DisplayName("序列化工具")
class SerializeUtilTest {

    @Test
    @DisplayName("serialize(null)=null；deserialize(null/空数组)=null")
    void testNullShortCircuit() {
        assertNull(SerializeUtil.serialize(null));
        assertNull(SerializeUtil.deserialize(null));
        assertNull(SerializeUtil.deserialize(new byte[0]));
    }

    @Test
    @DisplayName("String/List 往返一致")
    void testRoundTrip() {
        assertEquals("心飞物流", SerializeUtil.deserialize(SerializeUtil.serialize("心飞物流")));

        List<String> list = new ArrayList<>(List.of("a", "b", "c"));
        Object back = SerializeUtil.deserialize(SerializeUtil.serialize(list));
        assertEquals(list, back);
    }

    @Test
    @DisplayName("不可序列化对象 → XfException（含类型名）")
    void testUnserializableThrows() {
        XfException ex = assertThrows(XfException.class,
                () -> SerializeUtil.serialize(new Object()));
        assertTrue(ex.getMessage().contains("对象序列化失败"));
    }

    @Test
    @DisplayName("非法字节 → XfException（反序列化失败）")
    void testCorruptBytesThrow() {
        XfException ex = assertThrows(XfException.class,
                () -> SerializeUtil.deserialize(new byte[]{1, 2, 3, 4}));
        assertEquals("对象反序列化失败", ex.getMessage());
    }
}
