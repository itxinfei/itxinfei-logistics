package com.itxinfei.logistics.service.impl.loadplan;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.entity.DriverJob;
import com.itxinfei.logistics.entity.TaskTransport;
import com.itxinfei.logistics.mapper.DriverJobMapper;
import com.itxinfei.logistics.mapper.TaskTransportMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 改派挂起标志服务单测（《85》批 15/16）：纯 Mockito。
 *
 * @author itxinfei（心飞为你飞）
 */
class TransportTaskReassignFlagServiceImplTest {

    private TaskTransportMapper taskMapper;
    private DriverJobMapper jobMapper;
    private TransportTaskReassignFlagServiceImpl service;

    @BeforeAll
    static void initTableMeta() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, TaskTransport.class);
        TableInfoHelper.initTableInfo(assistant, DriverJob.class);
    }

    @BeforeEach
    void setUp() {
        taskMapper = mock(TaskTransportMapper.class);
        jobMapper = mock(DriverJobMapper.class);
        service = new TransportTaskReassignFlagServiceImpl(taskMapper, jobMapper);
        when(taskMapper.update(any(), any())).thenReturn(2);
    }

    @Test
    @DisplayName("按车挂起：置 reassign_pending=1 并写原因")
    void shouldPauseByTruck() {
        int rows = service.pauseByTruck(100L, "车辆故障");

        assertEquals(2, rows);
        ArgumentCaptor<Wrapper<TaskTransport>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(taskMapper).update(any(), captor.capture());
        String sqlSet = captor.getValue().getSqlSet();
        assertTrue(sqlSet.contains("reassign_pending"), sqlSet);
        assertTrue(sqlSet.contains("pause_reason"), sqlSet);
        String where = ((com.baomidou.mybatisplus.core.conditions.AbstractWrapper<?, ?, ?>) captor.getValue())
                .getSqlSegment();
        assertTrue(where.contains("truck_id"), where);
    }

    @Test
    @DisplayName("按车恢复：清标志、宽限时间与原因")
    void shouldResumeByTruck() {
        int rows = service.resumeByTruck(100L);

        assertEquals(2, rows);
        ArgumentCaptor<Wrapper<TaskTransport>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(taskMapper).update(any(), captor.capture());
        String sqlSet = captor.getValue().getSqlSet();
        assertTrue(sqlSet.contains("grace_until"), sqlSet);
        assertTrue(sqlSet.contains("pause_reason"), sqlSet);
    }

    @Test
    @DisplayName("按司机挂起：反查在途作业单取任务，并按 hint 车收窄")
    void shouldPauseByDriverViaJobs() {
        DriverJob job1 = new DriverJob();
        job1.setTaskTransportId(9002L);
        DriverJob job2 = new DriverJob();
        job2.setTaskTransportId(9003L);
        when(jobMapper.selectList(any())).thenReturn(List.of(job1, job2));

        int rows = service.pauseByDriver(300L, 100L, "司机下班");

        assertEquals(2, rows);
        ArgumentCaptor<Wrapper<TaskTransport>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(taskMapper).update(any(), captor.capture());
        String sqlSet = captor.getValue().getSqlSet();
        assertTrue(sqlSet.contains("reassign_pending"), sqlSet);
        // 只有司机离岗走宽限：到期未返岗由 dispatch 扫描转人工
        assertTrue(sqlSet.contains("grace_until"), sqlSet);
        // truck_id 是 where 条件（hint 收窄），不在 set 片段里
        String where = ((com.baomidou.mybatisplus.core.conditions.AbstractWrapper<?, ?, ?>) captor.getValue())
                .getSqlSegment();
        assertTrue(where.contains("truck_id"), where);
    }

    @Test
    @DisplayName("按车挂起：不写宽限——车辆故障没有「返岗」语义，直接等人工")
    void shouldNotWriteGraceForTruck() {
        service.pauseByTruck(100L, "车辆故障");

        ArgumentCaptor<Wrapper<TaskTransport>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(taskMapper).update(any(), captor.capture());
        assertFalse(captor.getValue().getSqlSet().contains("grace_until"), captor.getValue().getSqlSet());
    }

    @Test
    @DisplayName("司机无在途作业单：不动数据")
    void shouldNoopWhenDriverHasNoActiveJob() {
        when(jobMapper.selectList(any())).thenReturn(List.of());

        assertEquals(0, service.pauseByDriver(300L, 100L, "下班"));
        assertEquals(0, service.resumeByDriver(300L));
        verify(taskMapper, never()).update(any(), any());
    }

    @Test
    @DisplayName("主体为空：直接返回 0，不触碰 mapper")
    void shouldNoopOnNullSubject() {
        assertEquals(0, service.pauseByTruck(null, "x"));
        assertEquals(0, service.resumeByTruck(null));
        assertEquals(0, service.pauseByDriver(null, null, "x"));
        assertEquals(0, service.resumeByDriver(null));
        verify(taskMapper, never()).update(any(), any());
        verify(jobMapper, never()).selectList(any());
    }
}
