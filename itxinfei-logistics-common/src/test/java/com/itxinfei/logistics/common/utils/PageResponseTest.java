package com.itxinfei.logistics.common.utils;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 分页结果包装单测：builder / 全参构造（私有）/ 无参构造与访问器往返。
 */
@DisplayName("分页结果包装")
class PageResponseTest {

    @Test
    @DisplayName("builder 组装五个字段")
    void builderAssemblesAllFields() {
        PageResponse<String> page = PageResponse.<String>builder()
                .counts(100L)
                .pagesize(20)
                .pages(5L)
                .page(2)
                .items(List.of("a", "b"))
                .build();

        assertEquals(100L, page.getCounts());
        assertEquals(20, page.getPagesize());
        assertEquals(5L, page.getPages());
        assertEquals(2, page.getPage());
        assertEquals(List.of("a", "b"), page.getItems());
    }

    @Test
    @DisplayName("无参构造字段均为 null，setter 可回填")
    void noArgsConstructorLeavesNulls() {
        PageResponse<String> page = new PageResponse<>();
        assertNull(page.getCounts());
        assertNull(page.getPagesize());
        assertNull(page.getPages());
        assertNull(page.getPage());
        assertNull(page.getItems());

        page.setCounts(7L);
        page.setPagesize(10);
        page.setPages(1L);
        page.setPage(1);
        page.setItems(List.of("x"));

        assertEquals(7L, page.getCounts());
        assertEquals(10, page.getPagesize());
        assertEquals(1L, page.getPages());
        assertEquals(1, page.getPage());
        assertEquals(List.of("x"), page.getItems());
    }

    @Test
    @DisplayName("equals/hashCode 基于五字段（ Lombok @Data ）")
    void equalsAndHashCode() {
        PageResponse<String> a = PageResponse.<String>builder().counts(1L).page(1).items(List.of("a")).build();
        PageResponse<String> b = PageResponse.<String>builder().counts(1L).page(1).items(List.of("a")).build();
        PageResponse<String> c = PageResponse.<String>builder().counts(2L).page(1).items(List.of("a")).build();

        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        // 不同 counts 视为不等
        org.junit.jupiter.api.Assertions.assertNotEquals(a, c);
    }
}
