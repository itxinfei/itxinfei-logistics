package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.entity.CostShareConfig;
import com.itxinfei.logistics.entity.TaskCost;
import com.itxinfei.logistics.entity.TaskTransport;
import com.itxinfei.logistics.entity.TransportOrder;
import com.itxinfei.logistics.entity.TransportOrderTask;
import com.itxinfei.logistics.entity.WorkCostAllocation;
import com.itxinfei.logistics.mapper.CostShareConfigMapper;
import com.itxinfei.logistics.mapper.TaskCostMapper;
import com.itxinfei.logistics.mapper.TaskTransportMapper;
import com.itxinfei.logistics.mapper.TransportOrderMapper;
import com.itxinfei.logistics.mapper.TransportOrderTaskMapper;
import com.itxinfei.logistics.mapper.WorkCostAllocationMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * C26 分摊引擎编排单测（纯 Mockito，不启容器、不连库）：
 * 按趟重算的软删+批量插入、合计精确、无订单中止、RATIO 配置保存与全局 RATIO 拦截。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-27
 */
class CostAllocationServiceImplTest {

    private static final Long TASK_ID = 4293977575424L;
    private static final Long OPERATOR = 1000L;

    private TaskTransportMapper taskTransportMapper;
    private TransportOrderTaskMapper transportOrderTaskMapper;
    private TransportOrderMapper transportOrderMapper;
    private TaskCostMapper taskCostMapper;
    private WorkCostAllocationMapper allocationMapper;
    private CostShareConfigMapper shareConfigMapper;
    private CostAllocationServiceImpl service;

    @BeforeAll
    static void initTableMeta() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, WorkCostAllocation.class);
        TableInfoHelper.initTableInfo(assistant, CostShareConfig.class);
    }

    @BeforeEach
    void setUp() {
        taskTransportMapper = mock(TaskTransportMapper.class);
        transportOrderTaskMapper = mock(TransportOrderTaskMapper.class);
        transportOrderMapper = mock(TransportOrderMapper.class);
        taskCostMapper = mock(TaskCostMapper.class);
        allocationMapper = mock(WorkCostAllocationMapper.class);
        shareConfigMapper = mock(CostShareConfigMapper.class);

        service = new CostAllocationServiceImpl();
        ReflectionTestUtils.setField(service, "taskTransportMapper", taskTransportMapper);
        ReflectionTestUtils.setField(service, "transportOrderTaskMapper", transportOrderTaskMapper);
        ReflectionTestUtils.setField(service, "transportOrderMapper", transportOrderMapper);
        ReflectionTestUtils.setField(service, "taskCostMapper", taskCostMapper);
        ReflectionTestUtils.setField(service, "allocationMapper", allocationMapper);
        ReflectionTestUtils.setField(service, "shareConfigMapper", shareConfigMapper);
    }

    private TransportOrderTask link(long transportOrderId) {
        TransportOrderTask link = new TransportOrderTask();
        link.setTaskId(TASK_ID);
        link.setTransportOrderId(transportOrderId);
        return link;
    }

    private TransportOrder transportOrder(long id, long orderId) {
        TransportOrder to = new TransportOrder();
        to.setId(id);
        to.setOrderId(orderId);
        return to;
    }

    @Test
    @DisplayName("EQUAL 三单重算：软删旧批次 + 插 3 条，合计=100.00，同批次号")
    void allocateTask_equalThreeOrders_persistsAndSums() {
        when(taskTransportMapper.selectById(TASK_ID)).thenReturn(new TaskTransport());
        when(transportOrderTaskMapper.selectList(any()))
                .thenReturn(List.of(link(11L), link(12L), link(13L)));
        when(transportOrderMapper.selectList(any())).thenReturn(List.of(
                transportOrder(11L, 1001L),
                transportOrder(12L, 1002L),
                transportOrder(13L, 1003L)));
        TaskCost cost = new TaskCost();
        cost.setAmount(new BigDecimal("100.00"));
        when(taskCostMapper.selectList(any())).thenReturn(List.of(cost));
        when(allocationMapper.delete(any())).thenReturn(3);

        Map<String, Object> vo = service.allocateTask(TASK_ID, "EQUAL", OPERATOR);

        verify(allocationMapper, times(1)).delete(any());
        ArgumentCaptor<WorkCostAllocation> captor = ArgumentCaptor.forClass(WorkCostAllocation.class);
        verify(allocationMapper, times(3)).insert(captor.capture());

        BigDecimal sum = BigDecimal.ZERO;
        String batchNo = null;
        for (WorkCostAllocation row : captor.getAllValues()) {
            assertEquals(TASK_ID, row.getTaskTransportId());
            assertEquals(WorkCostAllocation.STRATEGY_EQUAL, row.getStrategy());
            assertEquals(0, row.getDegraded());
            assertNotNull(row.getBatchNo());
            batchNo = row.getBatchNo();
            sum = sum.add(row.getShareAmount());
        }
        assertEquals(0, sum.compareTo(new BigDecimal("100.00")));
        assertEquals(3, vo.get("orderCount"));
        assertEquals(batchNo, vo.get("batchNo"));
        assertEquals(0, ((BigDecimal) vo.get("allocatedSum")).compareTo(new BigDecimal("100.00")));
    }

    @Test
    @DisplayName("趟未关联有效订单：抛 400 且不删不写")
    void allocateTask_noOrders_aborts() {
        when(taskTransportMapper.selectById(TASK_ID)).thenReturn(new TaskTransport());
        when(transportOrderTaskMapper.selectList(any())).thenReturn(List.of());

        assertThrows(XfException.class,
                () -> service.allocateTask(TASK_ID, null, OPERATOR));
        verify(allocationMapper, never()).delete(any());
        verify(allocationMapper, never()).insert(any(WorkCostAllocation.class));
    }

    @Test
    @DisplayName("保存趟级 RATIO 配置：软删旧配置 + 1 头 3 明细")
    void saveConfig_ratio_persistsHeadAndDetails() {
        when(taskTransportMapper.selectById(TASK_ID)).thenReturn(new TaskTransport());
        when(shareConfigMapper.delete(any())).thenReturn(4);

        Map<Long, BigDecimal> ratios = new LinkedHashMap<>();
        ratios.put(1001L, new BigDecimal("0.5"));
        ratios.put(1002L, new BigDecimal("0.3"));
        ratios.put(1003L, new BigDecimal("0.2"));

        service.saveConfig(TASK_ID, "RATIO", ratios, "测试比例", OPERATOR);

        verify(shareConfigMapper, times(1)).delete(any());
        verify(shareConfigMapper, times(4)).insert(any(CostShareConfig.class));
    }

    @Test
    @DisplayName("RATIO 不允许设为全局默认（taskId 空）：直接拦截不写库")
    void saveConfig_globalRatio_rejected() {
        assertThrows(XfException.class, () -> service.saveConfig(
                null, "RATIO", Map.of(1001L, BigDecimal.ONE), null, OPERATOR));
        verify(shareConfigMapper, never()).delete(any());
        verify(shareConfigMapper, never()).insert(any(CostShareConfig.class));
    }
}
