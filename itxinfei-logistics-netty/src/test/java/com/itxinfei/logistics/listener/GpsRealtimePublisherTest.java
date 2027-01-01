package com.itxinfei.logistics.listener;

import com.itxinfei.logistics.config.RabbitConfig;
import com.itxinfei.logistics.event.GpsLocationUpdatedEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/** 实时 GPS 业务帧发布回归：发原始 JSON 字节，避免 String 二次序列化 */
@DisplayName("实时 GPS 业务帧发布端")
class GpsRealtimePublisherTest {

    @Test
    @DisplayName("onLocationUpdated 发送纯 JSON 原始字节")
    void publishRawJsonBytes() {
        RabbitTemplate template = mock(RabbitTemplate.class);
        GpsRealtimePublisher publisher = new GpsRealtimePublisher();
        ReflectionTestUtils.setField(publisher, "rabbitTemplate", template);
        ReflectionTestUtils.setField(publisher, "enabled", true);

        publisher.onLocationUpdated(new GpsLocationUpdatedEvent(
                "1", 501L, 1, new BigDecimal("114.293000"), new BigDecimal("30.590000"),
                null, null, null, 1L, "京AF5012"));

        ArgumentCaptor<Message> captor = ArgumentCaptor.forClass(Message.class);
        verify(template).send(eq(RabbitConfig.GPS_REALTIME_EXCHANGE), eq(RabbitConfig.GPS_REALTIME_ROUTING_KEY), captor.capture());
        String body = new String(captor.getValue().getBody(), StandardCharsets.UTF_8);
        assertTrue(body.startsWith("{"), "消息体应为 JSON 对象，不能带外层引号");
        assertTrue(body.contains("\"truckId\":501"), "应包含 truckId=501");
    }
}
