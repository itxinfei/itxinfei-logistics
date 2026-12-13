package com.itxinfei.logistics.mq;

import com.itxinfei.logistics.event.DomainEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * 领域事件发布器单测：sendRaw 成败语义、publish 的租户补齐与 MQ 投递；进程内重试路径耗时不测。
 */
@DisplayName("领域事件发布器")
class EventPublisherTest {

    private final RabbitTemplate rabbitTemplate = mock(RabbitTemplate.class);
    private final ObjectMapper objectMapper = JsonMapper.builder().build();
    private final EventPublisher publisher = new EventPublisher();

    private void wire() {
        ReflectionTestUtils.setField(publisher, "rabbitTemplate", rabbitTemplate);
        ReflectionTestUtils.setField(publisher, "objectMapper", objectMapper);
    }

    @AfterEach
    void cleanup() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    @DisplayName("sendRaw 成功返回 true 并发往领域事件交换机")
    void testSendRawSuccess() {
        wire();
        assertTrue(publisher.sendRaw("ORDER_CONFIRMED", "{\"eventId\":\"e1\"}"));
        verify(rabbitTemplate).convertAndSend(eq(EventPublisher.EXCHANGE_DOMAIN_EVENT),
                eq("ORDER_CONFIRMED"), eq("{\"eventId\":\"e1\"}"));
    }

    @Test
    @DisplayName("sendRaw 异常返回 false，不向上抛")
    void testSendRawFailure() {
        wire();
        doThrow(new RuntimeException("broker down")).when(rabbitTemplate)
                .convertAndSend(eq(EventPublisher.EXCHANGE_DOMAIN_EVENT), eq("K"), eq("P"));
        assertFalse(publisher.sendRaw("K", "P"));
    }

    @Test
    @DisplayName("publish：事件未带租户时从请求头补齐，并按 eventType 作 routingKey 投递")
    void testPublishTenantFromHeader() {
        wire();
        DomainEvent event = new DomainEvent("TEST_EVENT") { };
        org.springframework.mock.web.MockHttpServletRequest request =
                new org.springframework.mock.web.MockHttpServletRequest();
        request.addHeader("tenantId", "5");
        RequestContextHolder.setRequestAttributes(
                new org.springframework.web.context.request.ServletRequestAttributes(request));

        publisher.publish(event);

        assertEquals(5L, event.getTenantId());
        verify(rabbitTemplate).convertAndSend(eq(EventPublisher.EXCHANGE_DOMAIN_EVENT),
                eq("TEST_EVENT"), anyString());
    }

    @Test
    @DisplayName("publish：无任何租户来源时保持 null（消费端自行兜底）")
    void testPublishWithoutTenant() {
        wire();
        DomainEvent event = new DomainEvent("NO_TENANT_EVENT") { };
        RequestContextHolder.resetRequestAttributes();

        publisher.publish(event);

        assertNull(event.getTenantId());
        verify(rabbitTemplate).convertAndSend(eq(EventPublisher.EXCHANGE_DOMAIN_EVENT),
                eq("NO_TENANT_EVENT"), anyString());
    }
}
