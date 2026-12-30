package com.itxinfei.logistics.service.support;

import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.entity.SysDictItem;
import com.itxinfei.logistics.mapper.SysDictItemMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 取件时段归一单测（卡 A-2 / C24，拍板 o1：自由时间窗 + 字典归一）。
 *
 * <p>覆盖：未选时段、半空拒绝、字典缺失降级放行、单档命中、多档取 sort_value 最小、
 * 无命中拒绝、非法时刻、21-24 边界。</p>
 */
public class PickupTimeSlotResolverTest {

    private SysDictItemMapper dictItemMapper;
    private PickupTimeSlotResolver resolver;

    @BeforeEach
    public void setUp() {
        dictItemMapper = mock(SysDictItemMapper.class);
        resolver = new PickupTimeSlotResolver();
        ReflectionTestUtils.setField(resolver, "sysDictItemMapper", dictItemMapper);
    }

    private static SysDictItem slot(String value, int sortValue) {
        SysDictItem item = new SysDictItem();
        item.setValue(value);
        item.setSortValue(sortValue);
        return item;
    }

    @Test
    @DisplayName("三个时间字段全空 → null（未选时段，不收时段费）")
    public void resolve_allNull_returnsNull() {
        assertNull(resolver.resolve(null, null));
        assertNull(resolver.resolve("  ", ""));
    }

    @Test
    @DisplayName("只传开始或只传结束 → 400")
    public void resolve_halfFilled_throws() {
        assertThrows(XfException.class, () -> resolver.resolve("08:00", null));
        assertThrows(XfException.class, () -> resolver.resolve(null, "09:00"));
    }

    @Test
    @DisplayName("字典未配置任何启用档 → 降级放行返回 null（warn，不阻断下单）")
    public void resolve_noDictConfigured_fallbackNull() {
        when(dictItemMapper.listEnabledByDictCode(anyString())).thenReturn(Collections.emptyList());
        assertNull(resolver.resolve("08:00", "09:00"));
    }

    @Test
    @DisplayName("单档命中：08:00-09:00 命中 06-09")
    public void resolve_singleHit() {
        when(dictItemMapper.listEnabledByDictCode(anyString()))
                .thenReturn(List.of(slot("06-09", 3), slot("09-12", 4)));
        assertEquals("06-09", resolver.resolve("08:00", "09:00"));
    }

    @Test
    @DisplayName("多档交集命中取 sort_value 最小者：08:30-10:00 命中 06-09、09-12 → 06-09")
    public void resolve_multiHit_picksLowestSortValue() {
        when(dictItemMapper.listEnabledByDictCode(anyString()))
                .thenReturn(Arrays.asList(slot("06-09", 3), slot("09-12", 4)));
        assertEquals("06-09", resolver.resolve("08:30", "10:00"));
    }

    @Test
    @DisplayName("字典已配置但无任何档位命中 → 400 拒绝")
    public void resolve_noHit_throws() {
        when(dictItemMapper.listEnabledByDictCode(anyString()))
                .thenReturn(List.of(slot("09-12", 4), slot("12-15", 5)));
        XfException ex = assertThrows(XfException.class, () -> resolver.resolve("08:00", "08:30"));
        assertEquals(400, ex.getCode());
    }

    @Test
    @DisplayName("非法时刻 / 结束不晚于开始 → 400")
    public void resolve_badInput_throws() {
        when(dictItemMapper.listEnabledByDictCode(anyString()))
                .thenReturn(List.of(slot("06-09", 3)));
        assertThrows(XfException.class, () -> resolver.resolve("8:00", "09:00"));
        assertThrows(XfException.class, () -> resolver.resolve("09:00", "09:00"));
        assertThrows(XfException.class, () -> resolver.resolve("10:00", "09:00"));
    }

    @Test
    @DisplayName("21-24 档边界：23:30-23:59 命中 21-24")
    public void resolve_lastSlotBoundary() {
        when(dictItemMapper.listEnabledByDictCode(anyString()))
                .thenReturn(List.of(slot("18-21", 7), slot("21-24", 8)));
        assertEquals("21-24", resolver.resolve("23:30", "23:59"));
    }
}
