package com.itxinfei.logistics.common.utils;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 内存分页工具单测：页码修正、越界截断、空/ null 输入原样返回。
 */
@DisplayName("内存分页工具")
class RamPageUtilsTest {

    private List<Integer> data(int n) {
        List<Integer> list = new ArrayList<>();
        for (int i = 1; i <= n; i++) {
            list.add(i);
        }
        return list;
    }

    @Test
    @DisplayName("null / 空列表原样返回")
    void testNullAndEmpty() {
        assertNull(RamPageUtils.page(null, 1, 10));
        List<Integer> empty = new ArrayList<>();
        assertSame(empty, RamPageUtils.page(empty, 1, 10));
    }

    @Test
    @DisplayName("pageNum <= 0 按第 1 页处理")
    void testNonPositivePageNum() {
        assertEquals(List.of(1, 2), RamPageUtils.page(data(5), 0, 2));
        assertEquals(List.of(1, 2), RamPageUtils.page(data(5), -3, 2));
    }

    @Test
    @DisplayName("正常分页：第 2 页取对应区间")
    void testSecondPage() {
        // 0-based：第 2 页从下标 3（值 4）开始
        assertEquals(List.of(4, 5, 6), RamPageUtils.page(data(10), 2, 3));
    }

    @Test
    @DisplayName("末页不足 pageSize 时截断到末尾")
    void testLastPageTruncate() {
        assertEquals(List.of(9, 10), RamPageUtils.page(data(10), 3, 4));
    }

    @Test
    @DisplayName("起始下标越界 → 空列表")
    void testFromIndexBeyondSize() {
        assertTrue(RamPageUtils.page(data(3), 5, 2).isEmpty());
    }

    @Test
    @DisplayName("默认每页 10 条的重载")
    void testDefaultPageSizeOverload() {
        assertEquals(10, RamPageUtils.page(data(25), 1).size());
        assertEquals(List.of(11, 12), RamPageUtils.page(data(12), 2));
    }
}
