package com.itxinfei.logistics.auth.service;

import com.itxinfei.logistics.auth.common.BizException;
import com.itxinfei.logistics.auth.dto.TerminalRouteVO;
import com.itxinfei.logistics.auth.entity.TerminalRouteSnapshot;
import com.itxinfei.logistics.auth.mapper.TerminalRouteSnapshotMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * TerminalRouteSnapshotService 单测：日期校验、快照缺失口径、route_json 解析。
 * 不启 Spring 容器；生成入口不在本服务（属《109》），故只验证读路径。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("网点末端路线快照读取")
class TerminalRouteSnapshotServiceTest {

    @Mock
    private TerminalRouteSnapshotMapper snapshotMapper;

    @InjectMocks
    private TerminalRouteSnapshotService service;

    private static TerminalRouteSnapshot snapshot(LocalDate date, String routeJson) {
        TerminalRouteSnapshot s = new TerminalRouteSnapshot();
        s.setId(1L);
        s.setTenantId(1L);
        s.setDate(date);
        s.setStationId(10L);
        s.setCourierId(20L);
        s.setRouteJson(routeJson);
        s.setTotalMeters(12500);
        s.setAlgorithm(2);
        s.setAdjusted(0);
        s.setGeneratedAt(LocalDateTime.of(2026, 12, 21, 6, 0, 0));
        return s;
    }

    @Test
    @DisplayName("日期为空直接拒绝")
    void testNullDateRejected() {
        assertThrows(BizException.class, () -> service.getSnapshot(null));
        verify(snapshotMapper, never()).selectOne(any());
    }

    @Test
    @DisplayName("当日无快照：明确报「尚未生成」，不给空路线")
    void testMissingSnapshot() {
        when(snapshotMapper.selectOne(any())).thenReturn(null);

        BizException ex = assertThrows(BizException.class,
                () -> service.getSnapshot(LocalDate.of(2026, 12, 21)));
        assertTrue(ex.getMessage().contains("尚未生成"));
    }

    @Test
    @DisplayName("快照存在：字段与 route_json 落点正确映射，estimatedDurationSec 恒 null")
    void testSnapshotMapped() {
        when(snapshotMapper.selectOne(any())).thenReturn(snapshot(
                LocalDate.of(2026, 12, 21),
                "[{\"seq\":1,\"orderId\":1001,\"lat\":30.1,\"lng\":120.2},"
                        + "{\"seq\":2,\"orderId\":1002,\"lat\":30.3,\"lng\":120.4}]"));

        TerminalRouteVO vo = service.getSnapshot(LocalDate.of(2026, 12, 21));

        assertEquals(LocalDate.of(2026, 12, 21), vo.getDate());
        assertEquals(10L, vo.getStationId());
        assertEquals(20L, vo.getCourierId());
        assertEquals(12500, vo.getTotalMeters());
        assertEquals(2, vo.getAlgorithm());
        assertEquals(0, vo.getAdjusted());
        assertNotNull(vo.getGeneratedAt());
        assertNull(vo.getEstimatedDurationSec());

        List<TerminalRouteVO.Point> points = vo.getPoints();
        assertEquals(2, points.size());
        assertEquals(1, points.get(0).getSeq());
        assertEquals(1001L, points.get(0).getOrderId());
        assertEquals(30.1, points.get(0).getLat());
        assertEquals(120.2, points.get(0).getLng());
        assertEquals(2, points.get(1).getSeq());
    }

    @Test
    @DisplayName("route_json 为空白：落点返回空列表，不报错")
    void testBlankRouteJson() {
        when(snapshotMapper.selectOne(any())).thenReturn(snapshot(LocalDate.of(2026, 12, 21), "  "));

        TerminalRouteVO vo = service.getSnapshot(LocalDate.of(2026, 12, 21));
        assertNotNull(vo.getPoints());
        assertTrue(vo.getPoints().isEmpty());
    }

    @Test
    @DisplayName("route_json 格式异常：报数据格式异常，不把坏数据透给前端")
    void testMalformedRouteJson() {
        when(snapshotMapper.selectOne(any())).thenReturn(snapshot(LocalDate.of(2026, 12, 21), "{not-json"));

        BizException ex = assertThrows(BizException.class,
                () -> service.getSnapshot(LocalDate.of(2026, 12, 21)));
        assertTrue(ex.getMessage().contains("格式异常"));
    }
}
