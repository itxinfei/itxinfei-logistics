package com.itxinfei.logistics.service;

import com.itxinfei.logistics.controller.StreamController;
import com.itxinfei.logistics.event.GpsLocationUpdatedEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** 《89》§3.3.1 / 《134》AC-2：500ms 窗口聚合、按订阅车辆过滤、注销防泄漏单测 */
@DisplayName("实时 GPS SSE 广播")
class GpsSseBroadcasterTest {

    private static GpsLocationUpdatedEvent event(long truckId, String lng) {
        return new GpsLocationUpdatedEvent("1", truckId, 1, new BigDecimal(lng), new BigDecimal("39.90"),
                BigDecimal.valueOf(40), 90, null, truckId, "京A" + truckId);
    }

    @Test
    @DisplayName("500ms 窗口同车多条只发最新一帧，按订阅车辆过滤")
    void windowAggregationAndFilter() throws Exception {
        GpsSseBroadcaster broadcaster = new GpsSseBroadcaster();
        SseEmitter emitter = mock(SseEmitter.class);
        broadcaster.register(1L, "conn-1", emitter, Set.of(101L));

        broadcaster.onLocationUpdated(event(101L, "116.40"));
        broadcaster.onLocationUpdated(event(101L, "116.41"));
        broadcaster.onLocationUpdated(event(202L, "116.50"));
        broadcaster.flush();

        verify(emitter, times(1)).send(any(SseEmitter.SseEventBuilder.class));
        assertEquals(2, broadcaster.latestOf(List.of(101L, 202L)).size());
    }

    @Test
    @DisplayName("无订阅匹配车辆不发送；注销后连接不保留")
    void noMatchAndUnregister() throws Exception {
        GpsSseBroadcaster broadcaster = new GpsSseBroadcaster();
        SseEmitter emitter = mock(SseEmitter.class);
        broadcaster.register(1L, "conn-2", emitter, Set.of(999L));
        broadcaster.onLocationUpdated(event(101L, "116.40"));
        broadcaster.flush();
        verify(emitter, never()).send(any(SseEmitter.SseEventBuilder.class));

        broadcaster.unregister("conn-2");
        assertEquals(0, broadcaster.activeSessionCount());
    }

    @Test
    @DisplayName("keepalive 对活跃连接发送心跳，注销后不再发送")
    void keepalive() throws Exception {
        GpsSseBroadcaster broadcaster = new GpsSseBroadcaster();
        SseEmitter emitter = mock(SseEmitter.class);
        broadcaster.register(1L, "conn-3", emitter, Set.of());
        broadcaster.keepalive();
        verify(emitter, times(1)).send(any(SseEmitter.SseEventBuilder.class));
        broadcaster.unregister("conn-3");
        broadcaster.keepalive();
        verify(emitter, times(1)).send(any(SseEmitter.SseEventBuilder.class));
    }

    @Test
    @DisplayName("时序参数已外置到配置键，且无容器直接构造时保留默认值")
    void sseTimingExternalized() throws Exception {
        GpsSseBroadcaster broadcaster = new GpsSseBroadcaster();
        assertEquals(GpsSseBroadcaster.WINDOW_MS, broadcaster.getWindowMs());
        assertEquals(GpsSseBroadcaster.KEEPALIVE_MS, broadcaster.getKeepaliveMs());
        assertEquals("${xinfei.gps.sse.window-ms:500}",
                GpsSseBroadcaster.class.getMethod("flush").getAnnotation(Scheduled.class).fixedDelayString());
        assertEquals("${xinfei.gps.sse.keepalive-ms:15000}",
                GpsSseBroadcaster.class.getMethod("keepalive").getAnnotation(Scheduled.class).fixedDelayString());
        assertEquals("gpsSseTaskScheduler",
                GpsSseBroadcaster.class.getMethod("flush").getAnnotation(Scheduled.class).scheduler());
        assertEquals("gpsSseTaskScheduler",
                GpsSseBroadcaster.class.getMethod("keepalive").getAnnotation(Scheduled.class).scheduler());
        assertEquals("${xinfei.gps.sse.window-ms:500}",
                GpsSseBroadcaster.class.getDeclaredField("windowMs").getAnnotation(Value.class).value());
        assertEquals("${xinfei.gps.sse.keepalive-ms:15000}",
                GpsSseBroadcaster.class.getDeclaredField("keepaliveMs").getAnnotation(Value.class).value());
        assertEquals("${xinfei.gps.sse.emitter-timeout-ms:300000}",
                StreamController.class.getDeclaredField("emitterTimeoutMs").getAnnotation(Value.class).value());
    }
}
