package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.GpsTraceFeign;
import com.itxinfei.logistics.service.GpsSseBroadcaster;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 《134》AC-2 / 拍板 3：SSE 降级批量端点过滤与内存兜底单测 */
@DisplayName("实时 GPS 降级批量端点")
class GpsLatestControllerTest {

    private GpsTraceFeign gpsTraceFeign;
    private GpsSseBroadcaster broadcaster;
    private GpsLatestController controller;

    @BeforeEach
    void setUp() {
        gpsTraceFeign = mock(GpsTraceFeign.class);
        broadcaster = new GpsSseBroadcaster();
        controller = new GpsLatestController(gpsTraceFeign, broadcaster);
    }

    @Test
    @DisplayName("按 truckIds 过滤最新位置，坐标归一输出")
    void filterByTruckIds() {
        List<Map<String, Object>> rows = List.of(
                Map.of("businessId", 101L, "longitude", new BigDecimal("116.40"), "latitude", new BigDecimal("39.90"),
                        "licensePlate", "京A101"),
                Map.of("businessId", 202L, "longitude", new BigDecimal("116.50"), "latitude", new BigDecimal("39.95"),
                        "licensePlate", "京A202"));
        when(gpsTraceFeign.latestAll(any(), any())).thenReturn(Result.ok().put("data", rows));

        Result result = controller.latestBatch("101,999");
        assertEquals(0, result.get("code"));
        assertEquals("db", result.get("source"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) result.get("data");
        assertEquals(1, items.size());
        assertEquals(101L, items.get(0).get("truckId"));
    }

    @Test
    @DisplayName("Feign 不可达时回落进程内最近一帧")
    void fallbackToMemory() {
        when(gpsTraceFeign.latestAll(any(), any())).thenThrow(new RuntimeException("netty down"));
        broadcaster.onLocationUpdated(new com.itxinfei.logistics.event.GpsLocationUpdatedEvent(
                "1", 101L, 1, new BigDecimal("116.40"), new BigDecimal("39.90"), null, null, null, 1L, "京A101"));

        Result result = controller.latestBatch("101");
        assertEquals(0, result.get("code"));
        assertEquals("memory", result.get("source"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) result.get("data");
        assertEquals(1, items.size());
        assertEquals("京A101", items.get(0).get("licensePlate"));
    }

    @Test
    @DisplayName("空 truckIds 返回空列表（前端无订阅车辆时不报错）")
    void blankTruckIds() {
        Result result = controller.latestBatch(" , ");
        assertEquals(0, result.get("code"));
        assertEquals("none", result.get("source"));
        assertEquals(List.of(), result.get("data"));
    }

    @Test
    @DisplayName("超过 100 辆车返回 400")
    void tooManyTruckIds() {
        StringBuilder ids = new StringBuilder();
        for (long i = 1; i <= GpsLatestController.MAX_TRUCKS + 1; i++) {
            if (ids.length() > 0) {
                ids.append(',');
            }
            ids.append(i);
        }
        assertEquals(400, controller.latestBatch(ids.toString()).get("code"));
    }
}
