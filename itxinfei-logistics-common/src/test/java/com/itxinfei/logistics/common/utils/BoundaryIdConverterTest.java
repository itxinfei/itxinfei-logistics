package com.itxinfei.logistics.common.utils;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * BoundaryIdConverter（R-base-016）单测：确认四份旧 IdConverter 收口后的唯一语义来源行为稳定，
 * 重点是与 IdUtils 的分工差异——列表方法入参 null 返回 null（保持「不加 in 条件」语义）。
 */
class BoundaryIdConverterTest {

    @Test
    void toLongDelegatesToIdUtils() {
        assertEquals(Long.valueOf(123L), BoundaryIdConverter.toLong("123"));
        assertEquals(Long.valueOf(123L), BoundaryIdConverter.toLong(" 123 "));
        assertNull(BoundaryIdConverter.toLong(null));
        assertNull(BoundaryIdConverter.toLong(""));
        assertNull(BoundaryIdConverter.toLong("   "));
        assertNull(BoundaryIdConverter.toLong("abc"));
        assertNull(BoundaryIdConverter.toLong("12.0"));
    }

    @Test
    void toStrIsNullSafe() {
        assertEquals("123", BoundaryIdConverter.toStr(123L));
        assertNull(BoundaryIdConverter.toStr(null));
    }

    @Test
    void toIntegerParsesAndToleratesIllegal() {
        assertEquals(Integer.valueOf(110101), BoundaryIdConverter.toInteger("110101"));
        assertEquals(Integer.valueOf(110101), BoundaryIdConverter.toInteger(" 110101 "));
        assertNull(BoundaryIdConverter.toInteger(null));
        assertNull(BoundaryIdConverter.toInteger("  "));
        assertNull(BoundaryIdConverter.toInteger("abc"));
    }

    @Test
    void toLongListNullStaysNullSkippingIllegalItems() {
        assertNull(BoundaryIdConverter.toLongList(null), "null 必须保持 null，否则调用方会多拼 in 条件");
        assertEquals(List.of(), BoundaryIdConverter.toLongList(List.of()));
        assertEquals(Arrays.asList(1L, 3L),
                BoundaryIdConverter.toLongList(Arrays.asList("1", "x", "3")));
    }

    @Test
    void toStrListNullStaysNull() {
        assertNull(BoundaryIdConverter.toStrList(null));
        assertEquals(List.of(), BoundaryIdConverter.toStrList(List.of()));
        assertEquals(Arrays.asList("1", "3"),
                BoundaryIdConverter.toStrList(Arrays.asList(1L, 3L)));
    }

    @Test
    void toIntegerListNullStaysNullSkippingIllegalItems() {
        assertNull(BoundaryIdConverter.toIntegerList(null));
        assertEquals(List.of(), BoundaryIdConverter.toIntegerList(List.of()));
        assertEquals(Arrays.asList(110101, 110102),
                BoundaryIdConverter.toIntegerList(Arrays.asList("110101", "bad", "110102")));
    }
}
