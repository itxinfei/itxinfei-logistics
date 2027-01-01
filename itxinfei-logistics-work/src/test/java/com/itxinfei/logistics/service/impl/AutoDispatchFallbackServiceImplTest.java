package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.DTO.AutoDispatchResultDTO;
import com.itxinfei.logistics.DTO.UserDTO;
import com.itxinfei.logistics.constant.StaticStation;
import com.itxinfei.logistics.entity.TaskPickupDispatch;
import com.itxinfei.logistics.enums.pickuptask.PickupDispatchTaskAssignedStatus;
import com.itxinfei.logistics.feign.UserFeign;
import com.itxinfei.logistics.mapper.TaskPickupDispatchMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 自动派兜底单测（DIS-01 / D-43）。
 *
 * <p>锁定口径：超时未分配任务进兜底；同网点选负载最低快递员；无候选人转「待人工分配」；
 * CAS 条件写防并发重复派；远程失败降级不抛异常。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
@ExtendWith(MockitoExtension.class)
class AutoDispatchFallbackServiceImplTest {

    @Mock
    private TaskPickupDispatchMapper pickupDispatchTaskMapper;
    @Mock
    private UserFeign userFeign;

    private AutoDispatchFallbackServiceImpl service;

    /** LambdaWrapper 的列解析依赖 TableInfoHelper，纯 Mockito 单测需手动注册（与面单既有测试同法） */
    @BeforeAll
    static void initMybatisTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, TaskPickupDispatch.class);
    }

    @BeforeEach
    void setUp() {
        service = new AutoDispatchFallbackServiceImpl(pickupDispatchTaskMapper, userFeign);
        ReflectionTestUtils.setField(service, "overdueMinutes", 15L);
    }

    private static TaskPickupDispatch task(Long id, Long orgId, Integer assignedStatus) {
        TaskPickupDispatch task = new TaskPickupDispatch();
        task.setId(id);
        task.setOrderId(1000L + id);
        task.setTaskType(1);
        task.setStatus(1);
        task.setOrgId(orgId);
        task.setAssignedStatus(assignedStatus);
        task.setCreateTime(LocalDateTime.now().minusHours(1));
        return task;
    }

    private static UserDTO courier(Long id, boolean enabled) {
        UserDTO user = new UserDTO();
        user.setId(id);
        user.setName("快递员" + id);
        user.setStatus(enabled);
        return user;
    }

    @Test
    @DisplayName("同网点多任务：选负载最低的快递员，全部指派成功")
    void assignsToLowestLoadCourier() {
        List<TaskPickupDispatch> scanned = List.of(
                task(1L, 100L, PickupDispatchTaskAssignedStatus.TO_BE_DISTRIBUTED.getCode()),
                task(2L, 100L, PickupDispatchTaskAssignedStatus.TO_BE_DISTRIBUTED.getCode()));
        // 第一次 selectList＝兜底扫描；第二次＝负载统计（11 有 2 单未完成，12 有 1 单）
        when(pickupDispatchTaskMapper.selectList(any())).thenReturn(scanned)
                .thenReturn(List.of(activeTaskOfCourier(11L), activeTaskOfCourier(11L),
                        activeTaskOfCourier(12L)));
        when(userFeign.list(isNull(), eq(StaticStation.COURIER_ID), isNull(), eq(100L)))
                .thenReturn(List.of(courier(11L, true), courier(12L, true)));
        when(pickupDispatchTaskMapper.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        AutoDispatchResultDTO result = service.scanAndAssign(50);

        assertEquals(2, result.getScanned());
        assertEquals(2, result.getAssigned());
        assertEquals(0, result.getManualRequired());
        assertEquals(0, result.getConflict());
        assertEquals(0, result.getFailed());
        verify(pickupDispatchTaskMapper, times(2)).update(isNull(), any(LambdaUpdateWrapper.class));
    }

    @Test
    @DisplayName("选人口径：负载最低者优先，负载并列取 id 小者")
    void picksLowestLoadThenSmallestId() {
        UserDTO c11 = courier(11L, true);
        UserDTO c12 = courier(12L, true);

        assertNotNull(service.pickCourier(List.of(c11, c12), Map.of(11L, 9L, 12L, 1L)));
        assertEquals(12L, service.pickCourier(List.of(c11, c12), Map.of(11L, 9L, 12L, 1L)).getId());
        // 负载并列 → id 小者胜出
        assertEquals(11L, service.pickCourier(List.of(c11, c12), Map.of(11L, 2L, 12L, 2L)).getId());
        // 无负载记录视为 0，两人并列取 id 小者
        assertEquals(11L, service.pickCourier(List.of(c11, c12), Map.of()).getId());
        assertNull(service.pickCourier(List.of(), Map.of()));
    }

    @Test
    @DisplayName("网点无可用候选：任务转「待人工分配」，不硬派")
    void marksManualWhenNoCandidate() {
        List<TaskPickupDispatch> scanned = List.of(
                task(1L, 100L, PickupDispatchTaskAssignedStatus.TO_BE_DISTRIBUTED.getCode()));
        when(pickupDispatchTaskMapper.selectList(any())).thenReturn(scanned);
        when(userFeign.list(isNull(), eq(StaticStation.COURIER_ID), isNull(), eq(100L)))
                .thenReturn(List.of());
        when(pickupDispatchTaskMapper.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        AutoDispatchResultDTO result = service.scanAndAssign(50);

        assertEquals(1, result.getManualRequired());
        assertEquals(0, result.getAssigned());
        verify(pickupDispatchTaskMapper, times(1)).update(isNull(), any(LambdaUpdateWrapper.class));
    }

    @Test
    @DisplayName("任务无所属网点：跳过远程调用，直接转待人工")
    void skipsRemoteCallWhenOrgMissing() {
        List<TaskPickupDispatch> scanned = List.of(
                task(1L, null, PickupDispatchTaskAssignedStatus.TO_BE_DISTRIBUTED.getCode()));
        when(pickupDispatchTaskMapper.selectList(any())).thenReturn(scanned);
        when(pickupDispatchTaskMapper.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        AutoDispatchResultDTO result = service.scanAndAssign(50);

        assertEquals(1, result.getManualRequired());
        verifyNoInteractions(userFeign);
    }

    @Test
    @DisplayName("CAS 冲突：任务已被并发改派则计入冲突跳过")
    void countsConflictWhenCasFails() {
        List<TaskPickupDispatch> scanned = List.of(
                task(1L, 100L, PickupDispatchTaskAssignedStatus.TO_BE_DISTRIBUTED.getCode()));
        when(pickupDispatchTaskMapper.selectList(any())).thenReturn(scanned).thenReturn(List.of());
        when(userFeign.list(isNull(), eq(StaticStation.COURIER_ID), isNull(), eq(100L)))
                .thenReturn(List.of(courier(11L, true)));
        when(pickupDispatchTaskMapper.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(0);

        AutoDispatchResultDTO result = service.scanAndAssign(50);

        assertEquals(0, result.getAssigned());
        assertEquals(1, result.getConflict());
    }

    @Test
    @DisplayName("用户中心不可用：降级为转人工，不抛异常")
    void degradesWhenUserCenterFails() {
        List<TaskPickupDispatch> scanned = List.of(
                task(1L, 100L, PickupDispatchTaskAssignedStatus.TO_BE_DISTRIBUTED.getCode()));
        when(pickupDispatchTaskMapper.selectList(any())).thenReturn(scanned).thenReturn(List.of());
        when(userFeign.list(isNull(), eq(StaticStation.COURIER_ID), isNull(), eq(100L)))
                .thenThrow(new IllegalStateException("user-center down"));

        AutoDispatchResultDTO result = assertDoesNotThrow(() -> service.scanAndAssign(50));

        assertEquals(1, result.getManualRequired());
        assertEquals(0, result.getFailed());
    }

    @Test
    @DisplayName("待人工分配(3)的任务同样纳入兜底，可被指派")
    void assignsTaskAlreadyMarkedManual() {
        List<TaskPickupDispatch> scanned = List.of(
                task(1L, 100L, PickupDispatchTaskAssignedStatus.TO_BE_MANUAL_DISTRIBUTED.getCode()));
        when(pickupDispatchTaskMapper.selectList(any())).thenReturn(scanned).thenReturn(List.of());
        when(userFeign.list(isNull(), eq(StaticStation.COURIER_ID), isNull(), eq(100L)))
                .thenReturn(List.of(courier(11L, true)));
        when(pickupDispatchTaskMapper.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        AutoDispatchResultDTO result = service.scanAndAssign(50);

        assertEquals(1, result.getAssigned());
        assertEquals(0, result.getManualRequired());
    }

    @Test
    @DisplayName("无超时任务：不做任何远程调用与更新")
    void doesNothingWhenScanEmpty() {
        when(pickupDispatchTaskMapper.selectList(any())).thenReturn(List.of());

        AutoDispatchResultDTO result = service.scanAndAssign(50);

        assertEquals(0, result.getScanned());
        assertEquals(0, result.getAssigned());
        verifyNoInteractions(userFeign);
    }

    private static TaskPickupDispatch activeTaskOfCourier(Long courierId) {
        TaskPickupDispatch task = new TaskPickupDispatch();
        task.setId(System.nanoTime());
        task.setCourierId(courierId);
        task.setStatus(1);
        return task;
    }
}
