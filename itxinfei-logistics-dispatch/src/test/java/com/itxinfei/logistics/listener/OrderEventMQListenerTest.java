package com.itxinfei.logistics.listener;

import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.feign.NotifyFeign;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.service.MessageTemplateService;
import com.itxinfei.logistics.service.SmsNotificationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 订单事件监听器短信去重测试（B-2）
 *
 * <p>MQ 是 at-least-once：消费中途崩溃会重投，若不去重客户会收到重复短信。
 * 这里直接驱动私有方法 {@code sendOrderSms}，覆盖首投发送、窗口内跳过、
 * Redis 故障降级、发送失败回退去重键四条分支。</p>
 */
public class OrderEventMQListenerTest {

    private static final String ORDER_ID = "1001";
    private static final String TPL = "order.signed";

    private OrderEventMQListener listener;
    private OrderFeign orderFeign;
    private SmsNotificationService smsNotificationService;
    private MessageTemplateService messageTemplateService;
    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOps;

    @BeforeEach
    @SuppressWarnings("unchecked")
    public void setUp() {
        listener = new OrderEventMQListener();
        orderFeign = mock(OrderFeign.class);
        smsNotificationService = mock(SmsNotificationService.class);
        messageTemplateService = mock(MessageTemplateService.class);
        redisTemplate = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);

        OrderDTO order = new OrderDTO();
        order.setId(ORDER_ID);
        order.setReceiverPhone("13812345678");
        when(orderFeign.findById(ORDER_ID)).thenReturn(order);
        when(messageTemplateService.renderOrDefault(anyString(), any(), anyString()))
                .thenReturn("测试文案");
        when(redisTemplate.opsForValue()).thenReturn(valueOps);

        ReflectionTestUtils.setField(listener, "orderFeign", orderFeign);
        ReflectionTestUtils.setField(listener, "smsNotificationService", smsNotificationService);
        ReflectionTestUtils.setField(listener, "messageTemplateService", messageTemplateService);
        ReflectionTestUtils.setField(listener, "redisTemplate", redisTemplate);
        // 站内信 Feign 与本用例无关，给个 mock 避免空指针走到无关分支
        ReflectionTestUtils.setField(listener, "notifyFeign", mock(NotifyFeign.class));
    }

    private void invokeSendSms() {
        ReflectionTestUtils.invokeMethod(listener, "sendOrderSms", ORDER_ID, TPL, "兜底文案");
    }

    @Test
    @DisplayName("首次投递：拿到去重键后正常发送")
    public void testFirstDeliverySendsSms() {
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);

        invokeSendSms();

        verify(smsNotificationService, times(1)).sendSms(Mockito.eq("13812345678"), anyString());
    }

    @Test
    @DisplayName("窗口期内重投：已占用去重键则跳过，不再发第二条")
    public void testDuplicateDeliveryIsSkipped() {
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(false);

        invokeSendSms();

        verify(smsNotificationService, never()).sendSms(anyString(), anyString());
    }

    @Test
    @DisplayName("Redis 不可用：降级为不去重直接发送，不把短信通道一起拖垮")
    public void testRedisFailureDegradesToSend() {
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenThrow(new RuntimeException("connection refused"));

        invokeSendSms();

        verify(smsNotificationService, times(1)).sendSms(Mockito.eq("13812345678"), anyString());
    }

    @Test
    @DisplayName("真发送异常：回退去重键，允许 MQ 重投补发")
    public void testSendFailureRollsBackDedupeKey() {
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);
        doThrow(new RuntimeException("gateway down"))
                .when(smsNotificationService).sendSms(anyString(), anyString());

        invokeSendSms();

        verify(redisTemplate, times(1)).delete("sms:order:" + ORDER_ID + ":" + TPL);
    }
}
