package com.itxinfei.logistics.service.impl;

import com.itxinfei.logistics.entity.OrderStatusHistory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

/**
 * 订单状态流转历史服务单测（《112》§3.2 末端节点数据源）。
 *
 * <p>纯 Mockito，不启容器、不连库：重点验证三条口径——状态变化必落一行且字段完整、
 * 入参缺失不落库、落库失败只降级不抛回业务（避免拖垮订单状态变更本身）。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
public class OrderStatusHistoryServiceImplTest {

    @Test
    @DisplayName("状态变化正常落库：字段完整，source 缺省为 UPDATE_BY_ID")
    void recordSavesCompleteRow() {
        OrderStatusHistoryServiceImpl service = spy(new OrderStatusHistoryServiceImpl());

        service.record(1001L, 3, 4, 88L, null);

        ArgumentCaptor<OrderStatusHistory> captor = ArgumentCaptor.forClass(OrderStatusHistory.class);
        verify(service).save(captor.capture());
        OrderStatusHistory row = captor.getValue();
        assertEquals(1001L, row.getOrderId());
        assertEquals(3, row.getFromStatus());
        assertEquals(4, row.getToStatus());
        assertEquals(88L, row.getOperatorId());
        assertEquals(OrderStatusHistory.SOURCE_UPDATE_BY_ID, row.getSource());
        assertNotNull(row.getChangeTime());
    }

    @Test
    @DisplayName("入参缺失不落库：orderId 或 toStatus 为空直接返回，不产生垃圾行")
    void recordSkipsBlankParams() {
        OrderStatusHistoryServiceImpl service = spy(new OrderStatusHistoryServiceImpl());

        service.record(null, 3, 4, 88L, "X");
        service.record(1001L, 3, null, 88L, "X");

        verify(service, never()).save(any());
    }

    @Test
    @DisplayName("落库失败只降级：异常不抛回调用方（订单状态已写成功，不能被历史行拖垮）")
    void recordSwallowsFailure() {
        OrderStatusHistoryServiceImpl service = spy(new OrderStatusHistoryServiceImpl());
        doThrow(new RuntimeException("db down")).when(service).save(any());

        assertDoesNotThrow(() -> service.record(1001L, 3, 4, 88L, "X"));
    }

    @Test
    @DisplayName("按订单查历史：orderId 为空直接返回空表，不产生无意义查询")
    void listByOrderIdReturnsEmptyForBlank() {
        OrderStatusHistoryServiceImpl service = spy(new OrderStatusHistoryServiceImpl());

        assertTrue(service.listByOrderId(null).isEmpty());
        // 非空入参走 lambdaQuery 链（MP 链式 wrapper 不便纯 Mockito 复现），
        // 交由下一批接入聚合器时用 dev 库真实 SQL 冒烟验证
    }

    @Test
    @DisplayName("批量查历史：null / 空集合直接返回空表，避免拼出 IN () 语法错误")
    void listByOrderIdsReturnsEmptyForBlankInput() {
        OrderStatusHistoryServiceImpl service = spy(new OrderStatusHistoryServiceImpl());

        assertTrue(service.listByOrderIds(null).isEmpty());
        assertTrue(service.listByOrderIds(List.of()).isEmpty());
        // 非空入参的 SQL 行为交由 dev 库真实冒烟（见《112》§3.2 批次11 记录）
    }
}
