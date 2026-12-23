package com.itxinfei.logistics.common.utils;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 分页参数规范化单测：null/非法回退默认值、pageSize 上限 clamp 到 500、Number 宽类型收口。
 */
@DisplayName("分页参数规范化")
class PageQueryTest {

    @Test
    @DisplayName("页码：null/0/负数回退 1；正常值原样")
    void testPageFallback() {
        assertEquals(1, PageQuery.normalizePage(null, null));
        assertEquals(1, PageQuery.normalizePage(0, 10));
        assertEquals(1, PageQuery.normalizePage(-5L, 10));
        assertEquals(3, PageQuery.normalizePage(3, 10));
        // 宽类型：long / Long / Integer 均被 Number 收口
        assertEquals(7, PageQuery.normalizePage(7L, 10));
        assertEquals(8, PageQuery.normalizePage(Long.valueOf(8), 10));
    }

    @Test
    @DisplayName("页码上限：超过 MAX_PAGE clamp，且超大 long 不因转 int 溢出为负")
    void testPageClamp() {
        assertEquals(PageQuery.MAX_PAGE, PageQuery.normalizePage(PageQuery.MAX_PAGE + 1, 10));
        assertEquals(PageQuery.MAX_PAGE, PageQuery.normalizePage(Long.MAX_VALUE, 10));
        assertEquals(PageQuery.MAX_PAGE, PageQuery.normalizePage(100_000_000_000L, 10));
    }

    @Test
    @DisplayName("每页条数：null/0/负数回退 10；>500 clamp 到 500")
    void testPageSizeClamp() {
        assertEquals(10, PageQuery.normalizeSize(null, null));
        assertEquals(10, PageQuery.normalizeSize(1, 0));
        assertEquals(10, PageQuery.normalizeSize(1, -1));
        assertEquals(50, PageQuery.normalizeSize(1, 50));
        assertEquals(500, PageQuery.normalizeSize(1, 500));
        assertEquals(PageQuery.MAX_PAGE_SIZE, PageQuery.normalizeSize(1, 501));
        assertEquals(PageQuery.MAX_PAGE_SIZE, PageQuery.normalizeSize(1, 100_000));
    }

    @Test
    @DisplayName("normalize：返回 [page, pageSize] 且与单取方法一致")
    void testNormalizeArray() {
        assertArrayEquals(new int[]{2, 20}, PageQuery.normalize(2, 20));
        assertArrayEquals(new int[]{PageQuery.DEFAULT_PAGE, PageQuery.DEFAULT_PAGE_SIZE},
                PageQuery.normalize(null, null));
        assertArrayEquals(new int[]{1, PageQuery.MAX_PAGE_SIZE}, PageQuery.normalize(-3, 9999));
    }
}
