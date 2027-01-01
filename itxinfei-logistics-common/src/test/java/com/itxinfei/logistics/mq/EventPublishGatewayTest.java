package com.itxinfei.logistics.mq;

import com.itxinfei.logistics.common.utils.Result;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 事件发布网关单测（D13 BFF 侧兜底）
 *
 * <p>覆盖四条分支：① dispatch 首次/重试成功；② 连接类异常耗尽次数后降级直发成功；
 * ③ 服务端确定性拒绝（code != 0）不重试不直发；④ 降级直发亦失败返回 false。
 * 纯 Mockito，不启 Spring 上下文；{@code Thread.sleep} 走真实 300ms 间隔。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-09
 */
@ExtendWith(MockitoExtension.class)
class EventPublishGatewayTest {

    private static final String EVENT_TYPE = "ORDER_CONFIRMED";
    private static final String EVENT_ID = "evt-1";
    private static final String PAYLOAD = "{\"orderId\":1}";

    @Mock
    private EventPublisher eventPublisher;

    @Mock
    private Function<EventPublishCmd, Result> remotePublish;

    private EventPublishGateway gateway;

    @BeforeEach
    void setUp() {
        gateway = new EventPublishGateway(eventPublisher);
    }

    private EventPublishCmd cmd() {
        EventPublishCmd cmd = new EventPublishCmd();
        cmd.setEventId(EVENT_ID);
        cmd.setEventType(EVENT_TYPE);
        cmd.setPayload(PAYLOAD);
        cmd.setTenantId(1L);
        return cmd;
    }

    @Test
    void publishViaDispatch_首次成功_返回真且不降级直发() {
        when(remotePublish.apply(any())).thenReturn(Result.ok());

        assertTrue(gateway.publishViaDispatch(cmd(), remotePublish));
        verify(remotePublish, times(1)).apply(any());
        verify(eventPublisher, never()).sendRaw(any(), any());
    }

    @Test
    void publishViaDispatch_首次异常重试后成功_返回真且不降级直发() {
        when(remotePublish.apply(any()))
                .thenThrow(new RuntimeException("connection refused"))
                .thenReturn(Result.ok());

        assertTrue(gateway.publishViaDispatch(cmd(), remotePublish));
        verify(remotePublish, times(2)).apply(any());
        verify(eventPublisher, never()).sendRaw(any(), any());
    }

    @Test
    void publishViaDispatch_远端三次均异常_降级直发成功() {
        when(remotePublish.apply(any())).thenThrow(new RuntimeException("timeout"));
        when(eventPublisher.sendRaw(EVENT_TYPE, PAYLOAD)).thenReturn(true);

        assertTrue(gateway.publishViaDispatch(cmd(), remotePublish));
        verify(remotePublish, times(3)).apply(any());
        verify(eventPublisher, times(1)).sendRaw(EVENT_TYPE, PAYLOAD);
    }

    @Test
    void publishViaDispatch_服务端明确拒绝_立即返回假_不重试不直发() {
        when(remotePublish.apply(any())).thenReturn(Result.error(500, "非法事件"));

        assertFalse(gateway.publishViaDispatch(cmd(), remotePublish));
        // 确定性拒绝只调一次：重试与直发都无意义
        verify(remotePublish, times(1)).apply(any());
        verify(eventPublisher, never()).sendRaw(any(), any());
    }

    @Test
    void publishViaDispatch_远端三次无响应_降级直发成功() {
        when(remotePublish.apply(any())).thenReturn(null);
        when(eventPublisher.sendRaw(EVENT_TYPE, PAYLOAD)).thenReturn(true);

        assertTrue(gateway.publishViaDispatch(cmd(), remotePublish));
        verify(remotePublish, times(3)).apply(any());
        verify(eventPublisher, times(1)).sendRaw(EVENT_TYPE, PAYLOAD);
    }

    @Test
    void publishViaDispatch_降级直发三次仍失败_返回假() {
        when(remotePublish.apply(any())).thenThrow(new RuntimeException("timeout"));
        when(eventPublisher.sendRaw(any(), any())).thenReturn(false);

        assertFalse(gateway.publishViaDispatch(cmd(), remotePublish));
        verify(remotePublish, times(3)).apply(any());
        verify(eventPublisher, times(3)).sendRaw(EVENT_TYPE, PAYLOAD);
    }
}
