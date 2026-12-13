package com.itxinfei.logistics.common.loadplan.constant;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 货物类别常量单测：字面量即引擎比较真源，不可漂移。
 */
@DisplayName("货物类别常量")
class GoodsCategoryCodeTest {

    @Test
    @DisplayName("五个类别字面量固定")
    void categoryLiterals() {
        assertEquals("GENERAL", GoodsCategoryCode.GENERAL);
        assertEquals("HAZARDOUS", GoodsCategoryCode.HAZARDOUS);
        assertEquals("REFRIGERATED", GoodsCategoryCode.REFRIGERATED);
        assertEquals("FRESH", GoodsCategoryCode.FRESH);
        assertEquals("FRAGILE", GoodsCategoryCode.FRAGILE);
    }

    @Test
    @DisplayName("五类互不相同")
    void categoriesAreDistinct() {
        var cats = java.util.Set.of(
                GoodsCategoryCode.GENERAL,
                GoodsCategoryCode.HAZARDOUS,
                GoodsCategoryCode.REFRIGERATED,
                GoodsCategoryCode.FRESH,
                GoodsCategoryCode.FRAGILE);
        assertEquals(5, cats.size());
        assertTrue(cats.contains(GoodsCategoryCode.GENERAL));
    }
}
