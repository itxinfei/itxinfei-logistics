package com.itxinfei.logistics.listener;

import com.itxinfei.logistics.event.OrderConfirmedEvent;
import com.itxinfei.logistics.event.PickupCompletedEvent;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.service.OrderCustomerNotifier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 订单事件监听器委托测试（MSG-02）。
 *
 * <p>触达实现（站内信 + 短信）已于 2027-01-01 收敛到 {@link OrderCustomerNotifier}，
 * 去重的四条分支见 {@code OrderCustomerNotifierTest}；本类只锁一件事：
 * <b>监听器仍把各节点正确委托给统一出口</b>——防止后续有人把调用改回本地实现造成口径分叉。
 * 重点覆盖 2026-12-31 MSG-02 扩面新补的「订单确认」站内信。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-07-01
 */
public class OrderEventMQListenerTest {

    private static final String ORDER_ID = "1001";
    private static final String ORDER_NO = "PJ1001";
    private static final String TRANSPORT_ORDER_ID = "2001";

    private OrderEventMQListener listener;
    private tools.jackson.databind.ObjectMapper objectMapper;
    private OrderCustomerNotifier notifier;

    @BeforeEach
    void setUp() {
        listener = new OrderEventMQListener();
        objectMapper = mock(tools.jackson.databind.ObjectMapper.class);
        notifier = mock(OrderCustomerNotifier.class);

        ReflectionTestUtils.setField(listener, "objectMapper", objectMapper);
        ReflectionTestUtils.setField(listener, "orderCustomerNotifier", notifier);
        // 通知已被 mock 拦截，以下依赖不会被触达，注入仅为避免空指针
        ReflectionTestUtils.setField(listener, "orderFeign", mock(OrderFeign.class));
    }

    @Test
    @DisplayName("订单确认：短信之外补投客户站内信（MSG-02 扩面新增）")
    void confirmedEventNotifiesBothChannels() throws Exception {
        OrderConfirmedEvent event = new OrderConfirmedEvent(ORDER_ID, ORDER_NO, "9301",
                null, "寄件地址", "收件地址");
        when(objectMapper.readValue(anyString(), eq(OrderConfirmedEvent.class))).thenReturn(event);

        listener.handleOrderConfirmed("{}");

        verify(notifier).pushCustomerNotify(eq(ORDER_ID), eq("CONFIRMED"), eq("订单已确认"),
                contains(ORDER_NO));
        verify(notifier).sendOrderSms(eq(ORDER_ID), eq("order.confirmed"), contains(ORDER_NO));
    }

    @Test
    @DisplayName("揽收完成：既有节点委托关系不回退（站内信带运单号）")
    void pickupCompletedStillDelegates() throws Exception {
        PickupCompletedEvent event = new PickupCompletedEvent(
                ORDER_ID, TRANSPORT_ORDER_ID, "司机A", "任务A", "2027-01-01 10:00:00");
        when(objectMapper.readValue(anyString(), eq(PickupCompletedEvent.class))).thenReturn(event);

        listener.handlePickupCompleted("{}");

        verify(notifier).pushCustomerNotify(eq(ORDER_ID), eq("PICKED"), eq("快件已揽收"),
                contains(TRANSPORT_ORDER_ID));
        verify(notifier).sendOrderSms(eq(ORDER_ID), eq("order.picked"), anyString());
    }
}
