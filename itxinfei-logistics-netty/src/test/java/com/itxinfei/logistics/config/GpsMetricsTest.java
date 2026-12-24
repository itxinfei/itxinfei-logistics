package com.itxinfei.logistics.config;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * {@link GpsMetrics} 单测（R-netty-021）：确认指标名与计数生效，且未装配 registry 时静默降级。
 */
class GpsMetricsTest {

    @Test
    @DisplayName("registry 存在时按 xf.logistics.netty.* 计数")
    void testCounters() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        GpsMetrics metrics = new GpsMetrics();
        ReflectionTestUtils.setField(metrics, "meterRegistry", registry);

        metrics.frameOverlong();
        metrics.frameOverlong();
        metrics.frameChecksumMismatch();
        metrics.frameUnescapeInvalid();
        metrics.channelIdleClosed();

        assertEquals(2.0, registry.get("xf.logistics.netty.frame.overlong").counter().count());
        assertEquals(1.0, registry.get("xf.logistics.netty.frame.checksum-mismatch").counter().count());
        assertEquals(1.0, registry.get("xf.logistics.netty.frame.unescape-invalid").counter().count());
        assertEquals(1.0, registry.get("xf.logistics.netty.channel.idle-closed").counter().count());
    }

    @Test
    @DisplayName("未装配 registry（单测/降级）时计数为空操作，不影响主链路")
    void testNullRegistryIsNoop() {
        GpsMetrics metrics = new GpsMetrics();
        assertDoesNotThrow(() -> {
            metrics.frameOverlong();
            metrics.frameUnescapeInvalid();
            metrics.frameChecksumMismatch();
            metrics.channelError();
            metrics.channelIdleClosed();
        });
    }
}
