package com.itxinfei.logistics.auth.service;

import com.itxinfei.logistics.DTO.OutletStockChangeItemDTO;
import com.itxinfei.logistics.auth.common.BizException;
import com.itxinfei.logistics.auth.mapper.CoreOrgMapper;
import com.itxinfei.logistics.auth.service.internal.OrgQueryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 批量库存变更单测（《110》§3.2 库存同步批量化，2026-12-31）。
 *
 * <p>守住三件事：① 同一网点多条事件只做一次 UPDATE ② eventId 幂等 ③
 * 网点 UPDATE 抛错时清幂等键再上抛（否则重投被跳过＝永久丢一次库存变更）。</p>
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("网点库存批量变更")
class OutletServiceStockBatchTest {

    @Mock
    private CoreOrgMapper orgMapper;
    @Mock
    private OrgQueryService orgQueryService;
    @Mock
    private OrgService orgService;
    @Mock
    private StringRedisTemplate redis;
    @Mock
    private ValueOperations<String, String> valueOps;

    private OutletService outletService;

    @BeforeEach
    void setUp() {
        outletService = new OutletService(orgMapper, orgQueryService, orgService, redis);
        lenient().when(redis.opsForValue()).thenReturn(valueOps);
        lenient().when(valueOps.setIfAbsent(anyString(), anyString(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(true);
    }

    private OutletStockChangeItemDTO item(String eventId, Long orgId, Integer delta) {
        OutletStockChangeItemDTO dto = new OutletStockChangeItemDTO();
        dto.setEventId(eventId);
        dto.setOrgId(orgId);
        dto.setDelta(delta);
        return dto;
    }

    @Test
    @DisplayName("同网点三条事件合并成一次 UPDATE（+1/-1/+2 -> 净 +2）")
    void testMergeByOrg() {
        when(orgMapper.changeStock(anyLong(), anyInt())).thenReturn(1);

        List<OutletStockChangeItemDTO> items = new ArrayList<>();
        items.add(item("e1", 100L, 1));
        items.add(item("e2", 100L, -1));
        items.add(item("e3", 100L, 2));
        items.add(item("e4", 200L, -1));

        Map<String, Object> stat = outletService.changeStockBatch(items);

        assertEquals(4, stat.get("applied"));
        assertEquals(0, stat.get("duplicated"));
        assertEquals(2, stat.get("orgs"));
        // 网点 100 净 +2 一次 UPDATE、网点 200 净 -1 一次 UPDATE，共 2 次
        verify(orgMapper, times(2)).changeStock(anyLong(), anyInt());
        verify(orgMapper).changeStock(100L, 2);
        verify(orgMapper).changeStock(200L, -1);
    }

    @Test
    @DisplayName("幂等命中不重复计数，也不进聚合")
    void testDuplicateEventSkipped() {
        when(valueOps.setIfAbsent(anyString(), anyString(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(false);
        List<OutletStockChangeItemDTO> items = new ArrayList<>();
        items.add(item("dup", 100L, 1));

        Map<String, Object> stat = outletService.changeStockBatch(items);

        assertEquals(0, stat.get("applied"));
        assertEquals(1, stat.get("duplicated"));
        verify(orgMapper, never()).changeStock(anyLong(), anyInt());
    }

    @Test
    @DisplayName("网点不存在：不计成功，清幂等键并计入 missing")
    void testMissingOrgClearsKeys() {
        when(orgMapper.changeStock(anyLong(), anyInt())).thenReturn(0);
        List<OutletStockChangeItemDTO> items = new ArrayList<>();
        items.add(item("x1", 999L, 1));

        Map<String, Object> stat = outletService.changeStockBatch(items);

        assertEquals(1, stat.get("missing"));
        verify(redis, times(1)).delete("outlet:stock:evt:x1");
    }

    @Test
    @DisplayName("UPDATE 抛错：清掉该网点幂等键后上抛，重投能重做")
    void testUpdateFailureClearsKeysThenRethrows() {
        when(orgMapper.changeStock(anyLong(), anyInt())).thenThrow(new RuntimeException("db down"));
        List<OutletStockChangeItemDTO> items = new ArrayList<>();
        items.add(item("f1", 100L, 1));

        assertThrows(RuntimeException.class, () -> outletService.changeStockBatch(items));
        verify(redis, times(1)).delete("outlet:stock:evt:f1");
    }

    @Test
    @DisplayName("参数非法条目计入 invalid，不参与 UPDATE")
    void testInvalidItems() {
        List<OutletStockChangeItemDTO> items = new ArrayList<>();
        items.add(item(null, 100L, 1));
        items.add(item("ok", null, 1));
        items.add(item("zero", 100L, 0));

        Map<String, Object> stat = outletService.changeStockBatch(items);

        assertEquals(3, stat.get("invalid"));
        assertEquals(0, stat.get("applied"));
        verify(orgMapper, never()).changeStock(anyLong(), anyInt());
    }

    @Test
    @DisplayName("空批次与超限批次直接拒绝")
    void testEmptyAndOversizeRejected() {
        assertThrows(BizException.class, () -> outletService.changeStockBatch(List.of()));
        assertThrows(BizException.class, () -> outletService.changeStockBatch(null));
        List<OutletStockChangeItemDTO> tooMany = new ArrayList<>();
        for (int i = 0; i < 501; i++) {
            tooMany.add(item("e" + i, 100L, 1));
        }
        assertThrows(BizException.class, () -> outletService.changeStockBatch(tooMany));
    }

    @Test
    @DisplayName("同批 +1/-1 抵消（净 0）：事件标记生效但不碰库存列")
    void testNetZeroSkipsUpdate() {
        List<OutletStockChangeItemDTO> items = new ArrayList<>();
        items.add(item("z1", 100L, 1));
        items.add(item("z2", 100L, -1));

        Map<String, Object> stat = outletService.changeStockBatch(items);

        assertEquals(2, stat.get("applied"));
        verify(orgMapper, never()).changeStock(anyLong(), anyInt());
    }
}
