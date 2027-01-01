package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.itxinfei.logistics.DTO.TrackRouteVO;
import com.itxinfei.logistics.DTO.TrackSegmentVO;
import com.itxinfei.logistics.client.GeoRouteBatchClient;
import com.itxinfei.logistics.config.GpsAlertSettings;
import com.itxinfei.logistics.entity.LocationRecord;
import com.itxinfei.logistics.entity.StayPoint;
import com.itxinfei.logistics.service.ILocationRecordService;
import com.itxinfei.logistics.service.IStayPointService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 《93》§SPEC-3.5 降级语义单测：M1 不可用时逐段降级直线，且原始点出口坐标归一。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@DisplayName("轨迹纠偏服务")
class TrackServiceImplTest {

    private ILocationRecordService locationRecordService;
    private IStayPointService stayPointService;
    private GeoRouteBatchClient geoRouteBatchClient;
    private GpsAlertSettings gpsAlertSettings;
    private TrackServiceImpl service;

    @BeforeEach
    void setUp() {
        locationRecordService = mock(ILocationRecordService.class);
        stayPointService = mock(IStayPointService.class);
        geoRouteBatchClient = mock(GeoRouteBatchClient.class);
        gpsAlertSettings = mock(GpsAlertSettings.class);
        when(gpsAlertSettings.trackRouteBatchLimit()).thenReturn(10);
        service = new TrackServiceImpl(locationRecordService, stayPointService, geoRouteBatchClient, gpsAlertSettings);
    }

    @Test
    @DisplayName("取路全失败：每段降级直线、标记 fallback，原始点仍按口径归一")
    void degradesToStraightLineWhenRouteServiceFails() {
        when(locationRecordService.list(any(LambdaQueryWrapper.class))).thenReturn(trace(3));
        when(stayPointService.listByTruck(any(), any(), any())).thenReturn(new ArrayList<>());
        // 3 个点 = 2 段；客户端整批返回失败（HTTP/解析异常路径）
        when(geoRouteBatchClient.fetchSegments(anyList(), anyInt())).thenAnswer(invocation -> {
            int size = invocation.getArgument(0, List.class).size();
            List<GeoRouteBatchClient.SegmentResult> failed = new ArrayList<>();
            for (int i = 0; i < size; i++) {
                failed.add(GeoRouteBatchClient.SegmentResult.failed("Nacos 无实例"));
            }
            return failed;
        });

        TrackRouteVO vo = service.getTrackRoute(1L, LocalDateTime.now().minusHours(1), LocalDateTime.now(), null);

        assertEquals(2, vo.routePolyline().size());
        for (TrackSegmentVO segment : vo.routePolyline()) {
            assertTrue(segment.fallback(), "失败段必须标 fallback=true，供前端画虚线");
            assertNotNull(segment.points());
            assertEquals(2, segment.points().size(), "直线降级至少含起终点两个 BD09 点");
        }
        assertEquals(3, vo.rawPoints().size());
        LocationRecord first = vo.rawPoints().get(0);
        assertNotNull(first.getBd09Lng(), "原始点必须给出 BD09 出参供管理端百度底图直渲染");
        assertNotNull(first.getBd09Lat());
        assertNotNull(vo.stayPoints());
    }

    @Test
    @DisplayName("不足两点：不调用取路客户端，返回空路线")
    void singlePointSkipsRouteCalls() {
        when(locationRecordService.list(any(LambdaQueryWrapper.class))).thenReturn(trace(1));
        TrackRouteVO vo = service.getTrackRoute(1L, null, null, "HIGH");
        assertTrue(vo.routePolyline().isEmpty());
        org.mockito.Mockito.verifyNoInteractions(geoRouteBatchClient);
    }

    private static List<LocationRecord> trace(int count) {
        List<LocationRecord> records = new ArrayList<>(count);
        LocalDateTime base = LocalDateTime.of(2027, 1, 1, 8, 0, 0);
        // 中间点明显偏离首尾连线（约 4km），否则 Douglas-Peucker 会把 3 点压成 2 点，段数不足
        double[] lngs = {116.40, 116.41, 116.42};
        double[] lats = {39.90, 39.95, 39.90};
        for (int i = 0; i < count; i++) {
            LocationRecord record = new LocationRecord();
            record.setBusinessId(1L);
            record.setBusinessType(1);
            record.setLongitude(BigDecimal.valueOf(lngs[i]));
            record.setLatitude(BigDecimal.valueOf(lats[i]));
            record.setCoordSystem(1);
            record.setReportTime(base.plusMinutes(i * 5L));
            records.add(record);
        }
        return records;
    }
}
