package com.itxinfei.logistics.listener;

import com.itxinfei.logistics.mapper.OrderMapper;
import com.itxinfei.logistics.service.ISettlementOutboxService;
import com.itxinfei.logistics.service.SettlementService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * {@link SettlementDeliveredListener} 单测（R-oms-arch-002）。
 *
 * <p>重点验证：结算失败（返回 false 或抛异常）时都必须登记待发箱补偿，
 * 不能出现「消息已 ack 但没有任何补偿记录」的静默丢失。</p>
 */
class SettlementDeliveredListenerTest {

    private SettlementService settlementService;
    private ISettlementOutboxService outboxService;
    private OrderMapper orderMapper;
    private SettlementDeliveredListener listener;

    @BeforeEach
    void setUp() {
        settlementService = mock(SettlementService.class);
        outboxService = mock(ISettlementOutboxService.class);
        orderMapper = mock(OrderMapper.class);
        listener = new SettlementDeliveredListener();
        ReflectionTestUtils.setField(listener, "objectMapper", new ObjectMapper());
        ReflectionTestUtils.setField(listener, "settlementService", settlementService);
        ReflectionTestUtils.setField(listener, "settlementOutboxService", outboxService);
        ReflectionTestUtils.setField(listener, "orderMapper", orderMapper);
    }

    private static String message(boolean signed) {
        return "{\"orderId\":\"1\",\"transportOrderId\":\"T-1\"," +
                "\"signed\":" + signed + ",\"needSettlement\":true,\"tenantId\":1}";
    }

    @Test
    @DisplayName("settle 抛异常：按未结算处理并登记补偿，消息不外抛")
    void testSettleThrowsStillCompensates() {
        when(settlementService.settle(eq("1"), eq("T-1")))
                .thenThrow(new IllegalStateException("db down"));

        listener.onOrderDelivered(message(true));

        verify(outboxService).publish(eq(1L), eq("T-1"));
    }

    @Test
    @DisplayName("settle 返回 false：登记补偿")
    void testSettleReturnsFalseCompensates() {
        when(settlementService.settle(eq("1"), eq("T-1"))).thenReturn(false);

        listener.onOrderDelivered(message(true));

        verify(outboxService).publish(eq(1L), eq("T-1"));
    }

    @Test
    @DisplayName("settle 成功：不登记补偿")
    void testSettleSucceedsNoCompensation() {
        when(settlementService.settle(eq("1"), eq("T-1"))).thenReturn(true);

        listener.onOrderDelivered(message(true));

        verify(outboxService, never()).publish(any(), any());
    }

    @Test
    @DisplayName("拒收事件：既不结算也不登记补偿")
    void testRejectedOrderSkipped() {
        listener.onOrderDelivered(message(false));

        verifyNoInteractions(settlementService);
        verifyNoInteractions(outboxService);
    }
}
