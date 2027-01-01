package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.common.config.dynamic.DynamicConfigService;
import com.itxinfei.logistics.entity.TaskPickupDispatch;
import com.itxinfei.logistics.enums.pickuptask.PickupDispatchTaskAssignedStatus;
import com.itxinfei.logistics.enums.pickuptask.PickupDispatchTaskStatus;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 抢单单测（DIS-01 / D-56）。
 *
 * <p>锁定口径：只允许同网点「待人工分配(3)+待执行(1)+未绑定快递员」任务被抢；
 * 抢单成功 = CAS 更新为已分配(2)并绑定 courierId；并发冲突/已指派/跨网点/开关关闭一律业务拒绝。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
@ExtendWith(MockitoExtension.class)
class TaskPickupDispatchServiceImplGrabTest {

    private static final String CFG_GRAB_ENABLED = "pickup.grab.enabled";

    @Mock
    private TaskPickupDispatchMapper taskPickupDispatchMapper;

    @Mock
    private DynamicConfigService dynamicConfigService;

    private TaskPickupDispatchServiceImpl service;

    /** LambdaWrapper 的列解析依赖 TableInfoHelper，纯 Mockito 单测需手动注册 */
    @BeforeAll
    static void initMybatisTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, TaskPickupDispatch.class);
    }

    @BeforeEach
    void setUp() {
        service = new TaskPickupDispatchServiceImpl();
        ReflectionTestUtils.setField(service, "baseMapper", taskPickupDispatchMapper);
        ReflectionTestUtils.setField(service, "dynamicConfigService", dynamicConfigService);
    }

    private static TaskPickupDispatch manualTask(Long id, Long orgId, Integer status) {
        TaskPickupDispatch task = new TaskPickupDispatch();
        task.setId(id);
        task.setOrderId(9000L + id);
        task.setTaskType(1);
        task.setStatus(status);
        task.setOrgId(orgId);
        task.setAssignedStatus(PickupDispatchTaskAssignedStatus.TO_BE_MANUAL_DISTRIBUTED.getCode());
        return task;
    }

    @Test
    @DisplayName("同网点待人工分配任务：抢单成功，CAS 更新为已分配并绑定快递员")
    void grabSuccess() {
        when(dynamicConfigService.get(eq(CFG_GRAB_ENABLED), anyString())).thenReturn("true");
        when(taskPickupDispatchMapper.selectById(1001L)).thenReturn(manualTask(1001L, 100L, 1));
        when(taskPickupDispatchMapper.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        TaskPickupDispatch result = service.grab(1001L, 77L, 100L);

        assertEquals(PickupDispatchTaskAssignedStatus.DISTRIBUTED.getCode(), result.getAssignedStatus());
        assertEquals(77L, result.getCourierId());
        verify(taskPickupDispatchMapper).update(isNull(), any(LambdaUpdateWrapper.class));
    }

    @Test
    @DisplayName("任务已绑定快递员：拒绝且不发起更新")
    void rejectWhenAlreadyAssigned() {
        TaskPickupDispatch task = manualTask(1002L, 100L, 1);
        task.setCourierId(88L);
        when(dynamicConfigService.get(eq(CFG_GRAB_ENABLED), anyString())).thenReturn("true");
        when(taskPickupDispatchMapper.selectById(1002L)).thenReturn(task);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.grab(1002L, 77L, 100L));
        assertTrue(ex.getMessage().contains("已被抢走"));
        verify(taskPickupDispatchMapper, never()).update(isNull(), any(LambdaUpdateWrapper.class));
    }

    @Test
    @DisplayName("跨网点抢单：拒绝且不发起更新")
    void rejectCrossOrg() {
        when(dynamicConfigService.get(eq(CFG_GRAB_ENABLED), anyString())).thenReturn("true");
        when(taskPickupDispatchMapper.selectById(1003L)).thenReturn(manualTask(1003L, 200L, 1));

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.grab(1003L, 77L, 100L));
        assertTrue(ex.getMessage().contains("不属于您的网点"));
        verify(taskPickupDispatchMapper, never()).update(isNull(), any(LambdaUpdateWrapper.class));
    }

    @Test
    @DisplayName("抢单开关关闭：拒绝且不查任务")
    void rejectWhenSwitchOff() {
        when(dynamicConfigService.get(eq(CFG_GRAB_ENABLED), anyString())).thenReturn("false");

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.grab(1004L, 77L, 100L));
        assertTrue(ex.getMessage().contains("未开启"));
        verify(taskPickupDispatchMapper, never()).selectById(any());
    }

    @Test
    @DisplayName("并发冲突：CAS 更新 0 行按已被抢走拒绝")
    void rejectOnConcurrentConflict() {
        when(dynamicConfigService.get(eq(CFG_GRAB_ENABLED), anyString())).thenReturn("true");
        when(taskPickupDispatchMapper.selectById(1005L)).thenReturn(manualTask(1005L, 100L, 1));
        when(taskPickupDispatchMapper.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(0);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.grab(1005L, 77L, 100L));
        assertTrue(ex.getMessage().contains("已被抢走"));
    }

    @Test
    @DisplayName("任务非待执行状态：拒绝且不发起更新")
    void rejectNonPendingStatus() {
        when(dynamicConfigService.get(eq(CFG_GRAB_ENABLED), anyString())).thenReturn("true");
        when(taskPickupDispatchMapper.selectById(1006L))
                .thenReturn(manualTask(1006L, 100L, PickupDispatchTaskStatus.CANCELLED.getCode()));

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.grab(1006L, 77L, 100L));
        assertTrue(ex.getMessage().contains("待执行"));
        verify(taskPickupDispatchMapper, never()).update(isNull(), any(LambdaUpdateWrapper.class));
    }
}
