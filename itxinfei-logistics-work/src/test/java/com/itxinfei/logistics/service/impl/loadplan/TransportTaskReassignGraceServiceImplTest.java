package com.itxinfei.logistics.service.impl.loadplan;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.entity.TaskTransport;
import com.itxinfei.logistics.entity.loadplan.WorkLoadPlanOrder;
import com.itxinfei.logistics.mapper.TaskTransportMapper;
import com.itxinfei.logistics.mapper.loadplan.WorkLoadPlanOrderMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 在途改派宽限扫描服务单测（《85》批 20）：纯 Mockito。
 *
 * <p>重点覆盖：扫描三条件（挂起 + 有宽限 + 已到期）与上限夹紧、返回字段组装、
 * 清宽限只影响「挂起且有宽限」的行（幂等返回 false）。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
class TransportTaskReassignGraceServiceImplTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 27, 12, 0);

    private TaskTransportMapper taskMapper;
    private WorkLoadPlanOrderMapper orderMapper;
    private TransportTaskReassignGraceServiceImpl service;

    @BeforeAll
    static void initTableMeta() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, TaskTransport.class);
        TableInfoHelper.initTableInfo(assistant, WorkLoadPlanOrder.class);
    }

    @BeforeEach
    void setUp() {
        taskMapper = mock(TaskTransportMapper.class);
        orderMapper = mock(WorkLoadPlanOrderMapper.class);
        service = new TransportTaskReassignGraceServiceImpl(taskMapper, orderMapper);
    }

    @Test
    @DisplayName("无到期任务：返回空且不查货单")
    void shouldReturnEmptyWhenNoOverdue() {
        when(taskMapper.selectList(any())).thenReturn(List.of());

        assertTrue(service.listOverdue(NOW, 10).isEmpty());
        verify(orderMapper, never()).selectList(any());
    }

    @Test
    @DisplayName("扫描条件：仅挂起且有宽限且已到期；返回字段与货单组装")
    void shouldQueryByFlagAndGraceThenAssembleRows() {
        TaskTransport task = new TaskTransport();
        task.setId(9002L);
        task.setTruckId(100L);
        task.setStartOrgId(7L);
        task.setEndOrgId(8L);
        task.setPauseReason("司机下班");
        task.setGraceUntil(NOW.minusMinutes(1));
        when(taskMapper.selectList(any())).thenReturn(List.of(task));

        WorkLoadPlanOrder order = new WorkLoadPlanOrder();
        order.setTaskId(9002L);
        order.setOrderId(555L);
        when(orderMapper.selectList(any())).thenReturn(List.of(order));

        List<Map<String, Object>> rows = service.listOverdue(NOW, 10);

        assertEquals(1, rows.size());
        Map<String, Object> row = rows.get(0);
        assertEquals(9002L, row.get("taskId"));
        assertEquals(100L, row.get("truckId"));
        assertEquals(7L, row.get("startOrgId"));
        assertEquals("司机下班", row.get("pauseReason"));
        assertEquals(List.of(555L), row.get("orderIds"));

        ArgumentCaptor<Wrapper<TaskTransport>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(taskMapper).selectList(captor.capture());
        String where = ((com.baomidou.mybatisplus.core.conditions.AbstractWrapper<?, ?, ?>) captor.getValue())
                .getSqlSegment();
        assertTrue(where.contains("reassign_pending"), where);
        assertTrue(where.contains("grace_until"), where);
        // 上限透传到 last(limit)
        assertTrue(captor.getValue().getSqlSegment().contains("limit"), where);
    }

    @Test
    @DisplayName("上限夹紧：空/非正数取默认 500，超大值压到 500")
    void shouldClampLimit() {
        when(taskMapper.selectList(any())).thenReturn(List.of());

        service.listOverdue(NOW, null);
        assertEquals("limit 500", lastLimit());

        service.listOverdue(NOW, -1);
        assertEquals("limit 500", lastLimit());

        service.listOverdue(NOW, 9999);
        assertEquals("limit 500", lastLimit());

        service.listOverdue(NOW, 3);
        assertEquals("limit 3", lastLimit());
    }

    @Test
    @DisplayName("清宽限：set 清 grace_until，where 限定挂起且有宽限（防误清历史行）")
    void shouldClearGraceOnlyForPendingRows() {
        when(taskMapper.update(any(), any())).thenReturn(1);

        assertTrue(service.markHandoverDone(9002L));

        ArgumentCaptor<Wrapper<TaskTransport>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(taskMapper).update(any(), captor.capture());
        String sqlSet = captor.getValue().getSqlSet();
        assertTrue(sqlSet.contains("grace_until"), sqlSet);
        // 不清 reassign_pending：它是「仍在等人工」的状态位
        assertFalse(sqlSet.contains("reassign_pending"), sqlSet);
        String where = ((com.baomidou.mybatisplus.core.conditions.AbstractWrapper<?, ?, ?>) captor.getValue())
                .getSqlSegment();
        assertTrue(where.contains("id"), where);
        assertTrue(where.contains("reassign_pending"), where);
    }

    @Test
    @DisplayName("重复清宽限：无行命中返回 false（幂等）")
    void shouldReturnFalseWhenNothingUpdated() {
        when(taskMapper.update(any(), any())).thenReturn(0);

        assertFalse(service.markHandoverDone(9002L));
    }

    @Test
    @DisplayName("taskId 为空：不触碰 mapper")
    void shouldNoopOnNullTaskId() {
        assertFalse(service.markHandoverDone(null));
        verify(taskMapper, never()).update(any(), any());
    }

    @Test
    @DisplayName("挂起清单：不限宽限（无宽限/未到期都在内），按 grace_until 升序并带任务状态")
    void shouldListAllPendingRegardlessOfGrace() {
        TaskTransport noGrace = new TaskTransport();
        noGrace.setId(9003L);
        noGrace.setTruckId(101L);
        noGrace.setStatus(2);
        noGrace.setPauseReason("车辆故障");
        noGrace.setGraceUntil(null);

        TaskTransport notDue = new TaskTransport();
        notDue.setId(9004L);
        notDue.setTruckId(102L);
        notDue.setStatus(1);
        notDue.setPauseReason("司机离岗");
        notDue.setGraceUntil(NOW.plusMinutes(10));

        when(taskMapper.selectList(any())).thenReturn(List.of(noGrace, notDue));
        WorkLoadPlanOrder order = new WorkLoadPlanOrder();
        order.setTaskId(9003L);
        order.setOrderId(666L);
        when(orderMapper.selectList(any())).thenReturn(List.of(order));

        List<Map<String, Object>> rows = service.listPendingManual(10);

        assertEquals(2, rows.size());
        assertEquals(9003L, rows.get(0).get("taskId"));
        assertEquals(2, rows.get(0).get("taskStatus"));
        assertEquals("车辆故障", rows.get(0).get("pauseReason"));
        assertEquals(List.of(666L), rows.get(0).get("orderIds"));

        ArgumentCaptor<Wrapper<TaskTransport>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(taskMapper).selectList(captor.capture());
        String where = ((com.baomidou.mybatisplus.core.conditions.AbstractWrapper<?, ?, ?>) captor.getValue())
                .getSqlSegment();
        assertTrue(where.contains("reassign_pending"), where);
        // 与 listOverdue 的差别只在筛选：这里不判到期，只按 grace_until 升序排
        assertFalse(where.contains("grace_until <="), where);
        assertTrue(where.contains("ORDER BY"), where);
    }

    @Test
    @DisplayName("挂起清单：limit 空/超大一律夹到 500，合法值透传")
    void shouldClampLimitForPendingManual() {
        when(taskMapper.selectList(any())).thenReturn(List.of());

        service.listPendingManual(null);
        assertEquals("limit 500", lastLimit());

        service.listPendingManual(9999);
        assertEquals("limit 500", lastLimit());

        service.listPendingManual(3);
        assertEquals("limit 3", lastLimit());
    }

    /** 取上一次 selectList wrapper 的 last(limit N) 片段。 */
    private String lastLimit() {
        ArgumentCaptor<Wrapper<TaskTransport>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(taskMapper, org.mockito.Mockito.atLeastOnce()).selectList(captor.capture());
        Wrapper<TaskTransport> last = captor.getValue();
        String segment = ((com.baomidou.mybatisplus.core.conditions.AbstractWrapper<?, ?, ?>) last).getSqlSegment();
        return segment.substring(segment.lastIndexOf("limit")).trim();
    }
}
