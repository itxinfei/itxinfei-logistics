package com.itxinfei.logistics.service.impl;

import com.itxinfei.logistics.DTO.ordernode.OrderNodeNotifyRow;
import com.itxinfei.logistics.config.OrderNodeNotifyProperties;
import com.itxinfei.logistics.mapper.OrderNodeNotifyMapper;
import com.itxinfei.logistics.service.OrderCustomerNotifier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 订单节点触达扫描单测（MSG-02 扩面）。
 *
 * <p>覆盖：三节点扫描与文案占位符、无会员只发短信、未知节点跳过、单节点异常不影响其它节点、
 * 超长订单号截断。租户上下文由 Job 绑定，本类不碰。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
class OrderNodeNotifyServiceImplTest {

    private static final long TENANT_ID = 1L;

    private OrderNodeNotifyMapper mapper;
    private OrderCustomerNotifier notifier;
    private OrderNodeNotifyProperties properties;
    private OrderNodeNotifyServiceImpl service;

    @BeforeEach
    void setUp() {
        mapper = mock(OrderNodeNotifyMapper.class);
        notifier = mock(OrderCustomerNotifier.class);
        properties = new OrderNodeNotifyProperties();
        service = new OrderNodeNotifyServiceImpl(mapper, notifier, properties);
    }

    private static OrderNodeNotifyRow row(Long orderId, Long memberId, String orderNo) {
        OrderNodeNotifyRow row = new OrderNodeNotifyRow();
        row.setOrderId(orderId);
        row.setMemberId(memberId);
        row.setOrderNo(orderNo);
        row.setReceiverPhone("13800000001");
        return row;
    }

    @Test
    @DisplayName("三节点各扫到一单：状态码正确、两条通道都投、文案里的订单号已替换")
    void threeNodesDeliveredWithOrderNoSubstituted() {
        when(mapper.selectPendingOrders(anyInt(), anyString(), anyLong(), any(LocalDateTime.class), anyInt()))
                .thenReturn(List.of(row(9401L, 9301L, "PJ0001")))
                .thenReturn(List.of(row(9402L, 9302L, "PJ0002")))
                .thenReturn(List.of(row(9403L, 9303L, "PJ0003")));

        var result = service.scanAndNotify(TENANT_ID, LocalDateTime.now().minusHours(1));

        assertEquals(3, result.notified());
        assertEquals(0, result.failures().size());

        // 节点 → oms_order.status：12 已取消 / 9 派送中 / 7 网点出库（≈到达终端网点）
        verify(mapper).selectPendingOrders(eq(12), eq("CANCELLED"), eq(TENANT_ID), any(), anyInt());
        verify(mapper).selectPendingOrders(eq(9), eq("DISPATCHING"), eq(TENANT_ID), any(), anyInt());
        verify(mapper).selectPendingOrders(eq(7), eq("ARRIVED_END"), eq(TENANT_ID), any(), anyInt());

        ArgumentCaptor<String> title = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> content = ArgumentCaptor.forClass(String.class);
        verify(notifier, times(3)).pushCustomerNotify(anyString(), anyString(), title.capture(), content.capture());
        assertTrue(title.getAllValues().contains("订单已取消"));
        assertTrue(title.getAllValues().contains("快件派送中"));
        assertTrue(title.getAllValues().contains("快件已到终端网点"));
        assertTrue(content.getAllValues().stream().anyMatch(c -> c.contains("PJ0001") && !c.contains("{orderNo}")));
        assertTrue(content.getAllValues().stream().anyMatch(c -> c.contains("PJ0003")));

        // 三个新模板编码各自发出一次短信
        verify(notifier).sendOrderSms(eq("9401"), eq("order.cancelled"), anyString());
        verify(notifier).sendOrderSms(eq("9402"), eq("order.dispatching"), anyString());
        verify(notifier).sendOrderSms(eq("9403"), eq("order.arrived_end"), anyString());
    }

    @Test
    @DisplayName("无下单会员：不投站内信，仅发短信，不算失败")
    void memberlessOrderOnlySms() {
        when(mapper.selectPendingOrders(anyInt(), anyString(), anyLong(), any(), anyInt()))
                .thenReturn(List.of(row(9404L, null, "PJ0004")))
                .thenReturn(List.of())
                .thenReturn(List.of());

        var result = service.scanAndNotify(TENANT_ID, LocalDateTime.now());

        assertEquals(1, result.notified());
        verify(notifier, never()).pushCustomerNotify(eq("9404"), anyString(), anyString(), anyString());
        verify(notifier).sendOrderSms(eq("9404"), eq("order.cancelled"), anyString());
    }

    @Test
    @DisplayName("未登记的节点码：跳过并计数，不误投")
    void unknownNodeSkipped() {
        properties.setNodes(List.of("SOMETHING_NEW"));

        var result = service.scanAndNotify(TENANT_ID, LocalDateTime.now());

        assertEquals(0, result.notified());
        assertEquals(1, result.skipped());
        verify(mapper, never()).selectPendingOrders(anyInt(), anyString(), anyLong(), any(), anyInt());
    }

    @Test
    @DisplayName("单个节点异常：进 failures，其余节点照常投递")
    void oneNodeFailureDoesNotBreakOthers() {
        when(mapper.selectPendingOrders(anyInt(), anyString(), anyLong(), any(), anyInt()))
                .thenThrow(new IllegalStateException("db down"))
                .thenReturn(List.of(row(9405L, 9305L, "PJ0005")))
                .thenReturn(List.of());

        var result = service.scanAndNotify(TENANT_ID, LocalDateTime.now());

        assertEquals(1, result.notified());
        assertEquals(1, result.failures().size());
        assertTrue(result.failures().get(0).contains("CANCELLED"));
        verify(notifier).sendOrderSms(eq("9405"), eq("order.dispatching"), anyString());
    }

    @Test
    @DisplayName("超长订单号：站内信文案截断在列宽内，避免插入失败")
    void longOrderNoTruncated() {
        // 正常 order_no 只有 varchar(32)，这里故意给超长值验证防御性截断仍然生效
        String longOrderNo = "N".repeat(500);
        when(mapper.selectPendingOrders(anyInt(), anyString(), anyLong(), any(), anyInt()))
                .thenReturn(List.of(row(9406L, 9306L, longOrderNo)))
                .thenReturn(List.of())
                .thenReturn(List.of());

        var result = service.scanAndNotify(TENANT_ID, LocalDateTime.now());

        assertEquals(1, result.notified());
        ArgumentCaptor<String> title = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> content = ArgumentCaptor.forClass(String.class);
        verify(notifier).pushCustomerNotify(anyString(), anyString(), title.capture(), content.capture());
        assertTrue(title.getValue().length() <= 91, "标题实际长度 " + title.getValue().length());
        assertTrue(content.getValue().length() <= 481, "正文实际长度 " + content.getValue().length());
        assertTrue(content.getValue().endsWith("…"));
        assertFalse(content.getValue().contains("{orderNo}"));
    }

    @Test
    @DisplayName("订单号为空：文案回落订单ID")
    void blankOrderNoFallsBackToOrderId() {
        when(mapper.selectPendingOrders(anyInt(), anyString(), anyLong(), any(), anyInt()))
                .thenReturn(List.of(row(9407L, 9307L, "  ")))
                .thenReturn(List.of())
                .thenReturn(List.of());

        service.scanAndNotify(TENANT_ID, LocalDateTime.now());

        ArgumentCaptor<String> content = ArgumentCaptor.forClass(String.class);
        verify(notifier).pushCustomerNotify(anyString(), anyString(), anyString(), content.capture());
        assertTrue(content.getValue().contains("9407"));
    }
}
