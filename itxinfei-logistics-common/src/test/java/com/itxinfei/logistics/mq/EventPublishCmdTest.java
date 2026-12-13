package com.itxinfei.logistics.mq;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 领域事件发布命令单测：访问器往返、equals/hashCode、tenantId 可空。
 */
@DisplayName("领域事件发布命令")
class EventPublishCmdTest {

    @Test
    @DisplayName("无参构造字段为空，setter 回填")
    void accessorsRoundTrip() {
        EventPublishCmd cmd = new EventPublishCmd();
        assertNull(cmd.getEventId());
        assertNull(cmd.getEventType());
        assertNull(cmd.getPayload());
        assertNull(cmd.getTenantId());

        cmd.setEventId("evt-1");
        cmd.setEventType("ORDER_CONFIRMED");
        cmd.setPayload("{\"orderId\":\"ORD-1\"}");
        cmd.setTenantId(5L);

        assertEquals("evt-1", cmd.getEventId());
        assertEquals("ORDER_CONFIRMED", cmd.getEventType());
        assertEquals("{\"orderId\":\"ORD-1\"}", cmd.getPayload());
        assertEquals(5L, cmd.getTenantId());
    }

    @Test
    @DisplayName("equals/hashCode 基于四字段（ Lombok @Data ）")
    void equalsAndHashCode() {
        EventPublishCmd a = new EventPublishCmd();
        a.setEventId("e1");
        a.setEventType("T1");
        EventPublishCmd b = new EventPublishCmd();
        b.setEventId("e1");
        b.setEventType("T1");
        EventPublishCmd c = new EventPublishCmd();
        c.setEventId("e2");

        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertNotEquals(a, c);
    }
}
