package com.itxinfei.logistics.service;

import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.feign.NotifyFeign;
import com.itxinfei.logistics.feign.OrderFeign;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 客户触达统一出口单测（MSG-02）：站内信与短信去重四条分支。
 *
 * <p>去重逻辑原在 {@code OrderEventMQListener} 的私有方法里，2027-01-01 MSG-02 扩面时
 * 收敛到 {@link OrderCustomerNotifier}（事件驱动与扫描 Job 两条链路共用），本用例随逻辑迁移，
 * 覆盖口径不变：首投发送、窗口内跳过、Redis 故障降级、发送失败回退去重键。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
class OrderCustomerNotifierTest {

    private static final String ORDER_ID = "1001";
    private static final String TPL = "order.signed";

    private OrderCustomerNotifier notifier;
    private OrderFeign orderFeign;
    private NotifyFeign notifyFeign;
    private SmsNotificationService smsNotificationService;
    private MessageTemplateService messageTemplateService;
    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOps;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        notifier = new OrderCustomerNotifier();
        orderFeign = mock(OrderFeign.class);
        notifyFeign = mock(NotifyFeign.class);
        smsNotificationService = mock(SmsNotificationService.class);
        messageTemplateService = mock(MessageTemplateService.class);
        redisTemplate = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);

        OrderDTO order = new OrderDTO();
        order.setId(ORDER_ID);
        order.setMemberId(ORDER_ID);
        order.setReceiverPhone("13812345678");
        when(orderFeign.findById(ORDER_ID)).thenReturn(order);
        when(messageTemplateService.renderOrDefault(anyString(), any(), anyString()))
                .thenReturn("测试文案");
        when(redisTemplate.opsForValue()).thenReturn(valueOps);

        ReflectionTestUtils.setField(notifier, "orderFeign", orderFeign);
        ReflectionTestUtils.setField(notifier, "notifyFeign", notifyFeign);
        ReflectionTestUtils.setField(notifier, "smsNotificationService", smsNotificationService);
        ReflectionTestUtils.setField(notifier, "messageTemplateService", messageTemplateService);
        ReflectionTestUtils.setField(notifier, "redisTemplate", redisTemplate);
    }

    @Test
    @DisplayName("首次投递：拿到去重键后正常发送")
    void firstDeliverySendsSms() {
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);

        notifier.sendOrderSms(ORDER_ID, TPL, "兜底文案");

        verify(smsNotificationService, times(1)).sendSms(anyString(), anyString());
    }

    @Test
    @DisplayName("窗口期内重投：已占用去重键则跳过，不再发第二条")
    void duplicateDeliveryIsSkipped() {
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(false);

        notifier.sendOrderSms(ORDER_ID, TPL, "兜底文案");

        verify(smsNotificationService, never()).sendSms(anyString(), anyString());
    }

    @Test
    @DisplayName("Redis 不可用：降级为不去重直接发送，不把短信通道一起拖垮")
    void redisFailureDegradesToSend() {
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenThrow(new RuntimeException("connection refused"));

        notifier.sendOrderSms(ORDER_ID, TPL, "兜底文案");

        verify(smsNotificationService, times(1)).sendSms(anyString(), anyString());
    }

    @Test
    @DisplayName("真发送异常：回退去重键，允许 MQ 重投补发")
    void sendFailureRollsBackDedupeKey() {
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);
        doThrow(new RuntimeException("gateway down"))
                .when(smsNotificationService).sendSms(anyString(), anyString());

        notifier.sendOrderSms(ORDER_ID, TPL, "兜底文案");

        verify(redisTemplate, times(1)).delete("sms:order:" + ORDER_ID + ":" + TPL);
    }

    @Test
    @DisplayName("站内信：receiverType=2 投会员，businessType/node/订单id 口径精确匹配")
    void pushCustomerNotifyUsesMemberIdentity() {
        notifier.pushCustomerNotify(ORDER_ID, "CONFIRMED", "标题", "正文");

        verify(notifyFeign).push(eq(2), eq(1001L), eq(1), eq("ORDER"), eq(1001L),
                eq("CONFIRMED"), eq("标题"), eq("正文"), eq(false));
    }

    @Test
    @DisplayName("无下单会员：静默跳过站内信（这类单据只有短信通道）")
    void pushCustomerNotifySkipsWhenMemberMissing() {
        OrderDTO noMember = new OrderDTO();
        noMember.setId(ORDER_ID);
        when(orderFeign.findById(ORDER_ID)).thenReturn(noMember);

        notifier.pushCustomerNotify(ORDER_ID, "CONFIRMED", "标题", "正文");

        verify(notifyFeign, never()).push(any(), any(), any(), anyString(),
                any(), anyString(), anyString(), anyString(), any());
    }
}
