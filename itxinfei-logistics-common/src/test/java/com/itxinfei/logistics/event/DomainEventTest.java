package com.itxinfei.logistics.event;

import com.fasterxml.jackson.annotation.JsonFormat;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 领域事件基类单测：构造注入 eventType、默认版本与时间戳、eventId 唯一性、
 * eventTime 的序列化格式契约（@JsonFormat pattern）。
 */
@DisplayName("领域事件基类")
class DomainEventTest {

    /**
     * 测试用具体子类：暴露基类全参构造，验证字段覆盖语义。
     */
    private static class TestEvent extends DomainEvent {
        TestEvent() {
            super("TEST");
        }

        TestEvent(String eventId, String eventType, LocalDateTime eventTime,
                  String eventVersion, Long tenantId) {
            super(eventId, eventType, eventTime, eventVersion, tenantId);
        }
    }

    @Test
    @DisplayName("三个子类各自钉死 eventType，且带默认版本/时间/事件ID")
    void subclassesPinEventTypeAndDefaults() {
        OrderConfirmedEvent confirmed = new OrderConfirmedEvent();
        PickupCompletedEvent pickup = new PickupCompletedEvent();
        OrderDeliveredEvent delivered = new OrderDeliveredEvent();

        assertEquals("ORDER_CONFIRMED", confirmed.getEventType());
        assertEquals("PICKUP_COMPLETED", pickup.getEventType());
        assertEquals("ORDER_DELIVERED", delivered.getEventType());

        for (DomainEvent e : new DomainEvent[]{confirmed, pickup, delivered}) {
            assertEquals("1.0", e.getEventVersion(), "默认事件版本应为 1.0");
            assertNotNull(e.getEventTime(), "无参构造必须给 eventTime 赋值");
            assertNotNull(e.getEventId(), "无参构造必须生成 eventId");
            assertFalse(e.getEventId().isBlank(), "eventId 不应为空白");
        }
    }

    @Test
    @DisplayName("eventId 为 UUID 且多次构造互不重复")
    void eventIdIsUniqueUuid() {
        DomainEvent a = new OrderConfirmedEvent();
        DomainEvent b = new OrderConfirmedEvent();

        // 可被 UUID 解析即格式合法
        UUID.fromString(a.getEventId());
        UUID.fromString(b.getEventId());
        assertNotEquals(a.getEventId(), b.getEventId());
    }

    @Test
    @DisplayName("eventTime 钉死 yyyy-MM-dd HH:mm:ss 序列化契约")
    void eventTimeJsonFormatContract() throws NoSuchFieldException {
        Field field = DomainEvent.class.getDeclaredField("eventTime");
        JsonFormat format = field.getAnnotation(JsonFormat.class);

        assertNotNull(format, "eventTime 必须带 @JsonFormat 钉死契约");
        assertEquals("yyyy-MM-dd HH:mm:ss", format.pattern());
    }

    @Test
    @DisplayName("全参构造显式覆盖 eventId/eventType/eventTime，tenantId 可空")
    void allArgsConstructorOverridesDefaults() {
        LocalDateTime time = LocalDateTime.of(2026, 12, 13, 9, 0, 0);
        DomainEvent event = new TestEvent("evt-fixed", "TEST", time, "2.0", 5L);

        assertEquals("evt-fixed", event.getEventId());
        assertEquals("TEST", event.getEventType());
        assertEquals(time, event.getEventTime());
        assertEquals("2.0", event.getEventVersion());
        assertEquals(5L, event.getTenantId());
    }

    @Test
    @DisplayName("tenantId 缺省为 null（等待发布器补齐）")
    void tenantIdDefaultsToNull() {
        assertNull(new OrderConfirmedEvent().getTenantId());
    }

    @Test
    @DisplayName("子类业务字段往返；开关型字段默认 true")
    void subclassAccessorsAndSwitches() {
        OrderConfirmedEvent confirmed = new OrderConfirmedEvent(
                "ORD-1", "NO-1", "M-1", null, "发货地", "收货地");
        assertTrue(confirmed.isNeedPreSchedule(), "下单确认默认需要预调度");

        PickupCompletedEvent pickup = new PickupCompletedEvent(
                "ORD-2", "T-2", "C-2", "TASK-2", "2026-12-13 10:00:00");
        assertTrue(pickup.isNeedSchedule(), "揽收完成默认需要立即调度");
        assertEquals("C-2", pickup.getCourierId());

        OrderDeliveredEvent delivered = new OrderDeliveredEvent(
                "ORD-3", "T-3", true, "本人签收", "TASK-3", "C-3");
        assertTrue(delivered.isNeedSettlement(), "交付完成默认触发结算");
        assertTrue(delivered.isSigned());
        assertEquals("本人签收", delivered.getSignRemark());
    }

}
