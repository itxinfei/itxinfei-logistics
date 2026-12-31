package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.DTO.OutletStockChangeItemDTO;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.OutletStockOutbox;
import com.itxinfei.logistics.feign.OutletFeign;
import com.itxinfei.logistics.mapper.OutletStockOutboxMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 库存待发箱投递单测（《110》§3.2 库存同步批量化，2026-12-31）。
 *
 * <p>改造要点是「一批一次 Feign」，因此这里守两件事：① N 条事件只调一次 changeStockBatch
 * ② 批量失败时整批按退避重试（不能让某条静默丢）。</p>
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("网点库存待发箱投递")
class OutletStockOutboxServiceImplTest {

    @Mock
    private OutletStockOutboxMapper outboxMapper;
    @Mock
    private OutletFeign outletFeign;

    @InjectMocks
    private OutletStockOutboxServiceImpl service;

    /**
     * claim() 用 LambdaUpdateWrapper 取列名，纯单测（无 Spring/MyBatis 启动）里没有 TableInfo 缓存，
     * 必须先手工初始化一次，否则报「can not find lambda cache for this entity」。
     */
    @BeforeAll
    static void initTableInfo() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""),
                OutletStockOutbox.class);
    }

    private OutletStockOutbox box(Long id, String eventId, Long orgId, Integer delta) {
        OutletStockOutbox b = new OutletStockOutbox();
        b.setId(id);
        b.setEventId(eventId);
        b.setOrgId(orgId);
        b.setDelta(delta);
        b.setStatus(OutletStockOutbox.STATUS_PENDING);
        b.setRetryCount(0);
        return b;
    }

    @Test
    @DisplayName("三条待发送事件：只调一次批量接口，三条都置已发送")
    void testBatchSingleFeignCall() {
        when(outboxMapper.selectPending(anyInt(), any(LocalDateTime.class), anyInt()))
                .thenReturn(List.of(box(1L, "e1", 100L, 1), box(2L, "e2", 100L, -1), box(3L, "e3", 200L, 1)));
        when(outboxMapper.update(any(), any())).thenReturn(1);   // claim 成功
        when(outletFeign.changeStockBatch(any())).thenReturn(Result.ok());

        Map<String, Object> stat = service.retryPending();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<OutletStockChangeItemDTO>> captor = ArgumentCaptor.forClass(List.class);
        verify(outletFeign, times(1)).changeStockBatch(captor.capture());
        assertEquals(3, captor.getValue().size());
        verify(outletFeign, never()).changeStock(anyString(), anyLong(), anyInt());
        verify(outboxMapper, times(3)).markSent(anyLong(), anyInt(), anyInt(), any(LocalDateTime.class));
        assertEquals(3, stat.get("sent"));
        assertEquals(0, stat.get("failed"));
    }

    @Test
    @DisplayName("批量返回失败：整批按退避重试，一条都不置已发送")
    void testBatchFailureMarksAllRetry() {
        when(outboxMapper.selectPending(anyInt(), any(LocalDateTime.class), anyInt()))
                .thenReturn(List.of(box(1L, "e1", 100L, 1), box(2L, "e2", 200L, 1)));
        when(outboxMapper.update(any(), any())).thenReturn(1);
        when(outletFeign.changeStockBatch(any())).thenReturn(Result.error("服务降级"));

        Map<String, Object> stat = service.retryPending();

        verify(outboxMapper, never()).markSent(anyLong(), anyInt(), anyInt(), any(LocalDateTime.class));
        verify(outboxMapper, times(2)).markRetry(anyLong(), anyInt(), any(LocalDateTime.class),
                anyString(), any(LocalDateTime.class));
        assertEquals(0, stat.get("sent"));
        assertEquals(2, stat.get("failed"));
    }

    @Test
    @DisplayName("Feign 抛异常：整批重试，不吞异常也不静默成功")
    void testBatchExceptionMarksAllRetry() {
        when(outboxMapper.selectPending(anyInt(), any(LocalDateTime.class), anyInt()))
                .thenReturn(List.of(box(1L, "e1", 100L, 1)));
        when(outboxMapper.update(any(), any())).thenReturn(1);
        when(outletFeign.changeStockBatch(any())).thenThrow(new RuntimeException("timeout"));

        Map<String, Object> stat = service.retryPending();

        verify(outboxMapper, times(1)).markRetry(anyLong(), anyInt(), any(LocalDateTime.class),
                eq("timeout"), any(LocalDateTime.class));
        assertEquals(1, stat.get("failed"));
    }

    @Test
    @DisplayName("抢租约失败的事件不参与本批投递")
    void testClaimFailedSkipped() {
        when(outboxMapper.selectPending(anyInt(), any(LocalDateTime.class), anyInt()))
                .thenReturn(List.of(box(1L, "e1", 100L, 1)));
        when(outboxMapper.update(any(), any())).thenReturn(0);   // 抢不到

        Map<String, Object> stat = service.retryPending();

        verify(outletFeign, never()).changeStockBatch(any());
        assertEquals(0, stat.get("sent"));
        assertEquals(1, stat.get("scanned"));
    }
}
