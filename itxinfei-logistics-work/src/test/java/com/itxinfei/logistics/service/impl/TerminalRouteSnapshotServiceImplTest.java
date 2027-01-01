/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：末端路线快照写入服务测试
 */
package com.itxinfei.logistics.service.impl;

import com.itxinfei.logistics.DTO.TerminalRouteSnapshotDTO;
import com.itxinfei.logistics.entity.TerminalRouteSnapshot;
import com.itxinfei.logistics.mapper.TerminalRouteSnapshotMapper;
import com.itxinfei.logistics.service.ITerminalRouteSnapshotService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 锁四件事：首次写是新增、同日重算是覆盖（不新增行）、参数不足不落库、
 * route_json 口径为 {@code [{seq,orderId,lat,lng}]}。
 *
 * <p>背景：{@code terminal_route_snapshot} 此前全仓只有 auth 侧只读入口、
 * 没有任何写入端，表恒 0 行、网点离线包永远取不到数据。本测试守住刚补上的写入端。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@DisplayName("末端路线快照写入")
class TerminalRouteSnapshotServiceImplTest {

    private TerminalRouteSnapshotMapper mapper;
    private TerminalRouteSnapshotServiceImpl service;

    @BeforeEach
    void setUp() {
        mapper = mock(TerminalRouteSnapshotMapper.class);
        service = new TerminalRouteSnapshotServiceImpl(mapper);
        ReflectionTestUtils.setField(service, "snapshotMapper", mapper);
    }

    @Test
    @DisplayName("当日首次写入走新增，返回 1")
    void shouldInsertWhenNoSnapshotToday() {
        when(mapper.selectOne(any())).thenReturn(null);

        int result = service.upsert(dto());

        assertEquals(ITerminalRouteSnapshotService.INSERTED, result);
        ArgumentCaptor<TerminalRouteSnapshot> captor = ArgumentCaptor.forClass(TerminalRouteSnapshot.class);
        verify(mapper).insert(captor.capture());
        TerminalRouteSnapshot saved = captor.getValue();
        assertEquals(LocalDate.of(2026, 12, 31), saved.getDate());
        assertEquals(100L, saved.getStationId());
        assertEquals(9201L, saved.getCourierId());
        assertEquals(26132, saved.getTotalMeters());
        assertEquals(4, saved.getAlgorithm());
        assertEquals(0, saved.getAdjusted());
        assertEquals(0, saved.getDeleted());
        assertTrue(saved.getRouteJson().contains("\"seq\":1"));
        assertTrue(saved.getRouteJson().contains("\"orderId\":5001"));
        assertTrue(saved.getGeneratedAt() != null);
        verify(mapper, never()).updateById(any(TerminalRouteSnapshot.class));
    }

    @Test
    @DisplayName("同日重算覆盖已有快照，不新增行，返回 2")
    void shouldUpdateWhenSnapshotExists() {
        TerminalRouteSnapshot existing = new TerminalRouteSnapshot();
        existing.setId(9527L);
        when(mapper.selectOne(any())).thenReturn(existing);

        int result = service.upsert(dto());

        assertEquals(ITerminalRouteSnapshotService.UPDATED, result);
        ArgumentCaptor<TerminalRouteSnapshot> captor = ArgumentCaptor.forClass(TerminalRouteSnapshot.class);
        verify(mapper).updateById(captor.capture());
        assertEquals(9527L, captor.getValue().getId());
        assertEquals(26132, captor.getValue().getTotalMeters());
        verify(mapper, never()).insert(any(TerminalRouteSnapshot.class));
    }

    @Test
    @DisplayName("date 缺失不落库")
    void shouldSkipWhenDateMissing() {
        TerminalRouteSnapshotDTO dto = dto();
        dto.setDate(null);

        assertEquals(0, service.upsert(dto));
        verify(mapper, never()).selectOne(any());
        verify(mapper, never()).insert(any(TerminalRouteSnapshot.class));
    }

    @Test
    @DisplayName("无落点不落库（避免写出空路线让离线包显示空白）")
    void shouldSkipWhenNoPoints() {
        TerminalRouteSnapshotDTO dto = dto();
        dto.setPoints(new ArrayList<>());

        assertEquals(0, service.upsert(dto));
        verify(mapper, never()).insert(any(TerminalRouteSnapshot.class));
    }

    @Test
    @DisplayName("人工调序写 adjusted=1、algorithm=5（拖拽留痕不能丢）")
    void shouldPersistAdjustedFlag() {
        when(mapper.selectOne(any())).thenReturn(null);
        TerminalRouteSnapshotDTO dto = dto();
        dto.setAlgorithm(5);
        dto.setAdjusted(1);

        assertEquals(ITerminalRouteSnapshotService.INSERTED, service.upsert(dto));

        ArgumentCaptor<TerminalRouteSnapshot> captor = ArgumentCaptor.forClass(TerminalRouteSnapshot.class);
        verify(mapper).insert(captor.capture());
        assertEquals(1, captor.getValue().getAdjusted());
        assertEquals(5, captor.getValue().getAlgorithm());
    }

    @Test
    @DisplayName("系统重算覆盖人工调过的行时如实改回 adjusted=0，不留与顺序不符的 1")
    void shouldResetAdjustedWhenSystemRecalculateOverwrites() {
        TerminalRouteSnapshot existing = new TerminalRouteSnapshot();
        existing.setId(9527L);
        existing.setAdjusted(1);
        when(mapper.selectOne(any())).thenReturn(existing);

        assertEquals(ITerminalRouteSnapshotService.UPDATED, service.upsert(dto()));

        ArgumentCaptor<TerminalRouteSnapshot> captor = ArgumentCaptor.forClass(TerminalRouteSnapshot.class);
        verify(mapper).updateById(captor.capture());
        assertEquals(0, captor.getValue().getAdjusted());
    }

    private TerminalRouteSnapshotDTO dto() {
        TerminalRouteSnapshotDTO dto = new TerminalRouteSnapshotDTO();
        dto.setDate(LocalDate.of(2026, 12, 31));
        dto.setStationId(100L);
        dto.setCourierId(9201L);
        dto.setTotalMeters(26132);
        dto.setAlgorithm(4);

        List<TerminalRouteSnapshotDTO.Point> points = new ArrayList<>();
        points.add(point(1, 5001L, 30.5012, 114.3121));
        points.add(point(2, 5002L, 30.5123, 114.3322));
        dto.setPoints(points);
        return dto;
    }

    private TerminalRouteSnapshotDTO.Point point(int seq, Long orderId, double lat, double lng) {
        TerminalRouteSnapshotDTO.Point point = new TerminalRouteSnapshotDTO.Point();
        point.setSeq(seq);
        point.setOrderId(orderId);
        point.setLat(lat);
        point.setLng(lng);
        return point;
    }
}
