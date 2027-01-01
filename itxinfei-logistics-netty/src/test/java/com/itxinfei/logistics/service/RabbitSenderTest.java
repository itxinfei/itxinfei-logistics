package com.itxinfei.logistics.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/** GPS 轨迹消息原始字节发送回归：防止 convertAndSend(String) 二次序列化（2026-12-30 实推缺陷） */
@DisplayName("GPS RabbitMQ 发送端")
class RabbitSenderTest {

    @Test
    @DisplayName("sendGpsTrace 发送纯 JSON 原始字节，不带外层引号与转义")
    void sendRawJsonBytes() {
        RabbitTemplate template = mock(RabbitTemplate.class);
        RabbitSender sender = new RabbitSender();
        ReflectionTestUtils.setField(sender, "rabbitTemplate", template);

        String payload = "{\"businessId\":\"501\",\"lng\":\"114.293000\",\"lat\":\"30.590000\"}";
        assertEquals(true, sender.sendGpsTrace("501", payload));

        ArgumentCaptor<Message> captor = ArgumentCaptor.forClass(Message.class);
        verify(template).send(eq(RabbitSender.GPS_EXCHANGE), eq("gps.501"), captor.capture());
        String body = new String(captor.getValue().getBody(), StandardCharsets.UTF_8);
        assertEquals(payload, body);
    }
}
