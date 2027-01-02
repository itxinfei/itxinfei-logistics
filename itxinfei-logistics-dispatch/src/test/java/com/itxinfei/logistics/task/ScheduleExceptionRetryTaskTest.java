package com.itxinfei.logistics.task;

import com.itxinfei.logistics.DTO.ScheduleJobDTO;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.entity.ScheduleExceptionOrder;
import com.itxinfei.logistics.service.IScheduleExceptionOrderService;
import com.itxinfei.logistics.service.IScheduleJobService;
import com.xxl.job.core.context.XxlJobHelper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 异常调度单重试任务单测（2027-01-01 多租户缺口修复）。
 *
 * <p>锁死两件事：① 缺 tenantIds 时拒绝执行并 handleFail（拒绝带租户 0 扫库）；
 * ② 逐租户绑定 {@link TenantContextHolder} 后再取待处理单——{@code disp_exception_order}
 * 受多租户拦截器约束，dev 库实测 9 行全部 tenant_id=1、零行 0，漏设上下文必然恒扫空。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ScheduleExceptionRetryTaskTest {

    @Mock
    private IScheduleExceptionOrderService scheduleExceptionOrderService;

    @Mock
    private IScheduleJobService scheduleJobService;

    @InjectMocks
    private ScheduleExceptionRetryTask task;

    private ScheduleExceptionOrder order(long orgId) {
        ScheduleExceptionOrder entity = new ScheduleExceptionOrder();
        entity.setOrgId(orgId);
        return entity;
    }

    @Test
    @DisplayName("缺 tenantIds：handleFail 且不查待处理单（拒绝带租户 0 执行）")
    void missingTenantIdsFailsWithoutQuery() {
        when(scheduleExceptionOrderService.listPending()).thenReturn(List.of());
        try (MockedStatic<XxlJobHelper> xxl = mockStatic(XxlJobHelper.class)) {
            xxl.when(XxlJobHelper::getJobParam).thenReturn("tenantIds=");

            task.retryPendingExceptions();

            xxl.verify(() -> XxlJobHelper.handleFail(anyString()));
            xxl.verify(() -> XxlJobHelper.handleSuccess(anyString()), never());
        }
        verify(scheduleExceptionOrderService, never()).listPending();
    }

    @Test
    @DisplayName("逐租户设置上下文：每租户各查一次，结束后清理，避免线程复用串租户")
    void setsTenantPerIterationAndClears() {
        when(scheduleExceptionOrderService.listPending()).thenReturn(List.of());
        try (MockedStatic<XxlJobHelper> xxl = mockStatic(XxlJobHelper.class)) {
            xxl.when(XxlJobHelper::getJobParam).thenReturn("tenantIds=1,2");

            List<Long> seen = new ArrayList<>();
            doAnswer(inv -> {
                seen.add(TenantContextHolder.getTenantId());
                return List.of();
            }).when(scheduleExceptionOrderService).listPending();

            task.retryPendingExceptions();

            assertEquals(List.of(1L, 2L), seen);
            xxl.verify(() -> XxlJobHelper.handleSuccess(anyString()));
            xxl.verify(() -> XxlJobHelper.handleFail(anyString()), never());
        }
        verify(scheduleExceptionOrderService, times(2)).listPending();
        assertNull(TenantContextHolder.getTenantId());
    }

    @Test
    @DisplayName("有数据时按机构触发重试；机构未配置调度任务计入跳过")
    void triggersRetryPerAgency() {
        ScheduleJobDTO job = new ScheduleJobDTO();
        job.setId(55L);
        when(scheduleExceptionOrderService.listPending()).thenReturn(List.of(order(7L)));
        when(scheduleJobService.getByOrgId(7L)).thenReturn(job);
        try (MockedStatic<XxlJobHelper> xxl = mockStatic(XxlJobHelper.class)) {
            xxl.when(XxlJobHelper::getJobParam).thenReturn("tenantIds=1");

            task.retryPendingExceptions();

            xxl.verify(() -> XxlJobHelper.handleSuccess(anyString()));
        }
        verify(scheduleJobService).getByOrgId(7L);
        // 数组参数不能直接 equals（Long[] 是引用相等），用 argThat 比内容
        verify(scheduleJobService).run(argThat(ids -> ids != null && ids.length == 1 && Long.valueOf(55L).equals(ids[0])));
    }

    @Test
    @DisplayName("单租户扫描异常不拖垮其余租户：其余照查，且以 handleFail 收口")
    void oneTenantFailureDoesNotAbortOthers() {
        when(scheduleExceptionOrderService.listPending())
                .thenThrow(new IllegalStateException("boom"))
                .thenReturn(List.of());
        try (MockedStatic<XxlJobHelper> xxl = mockStatic(XxlJobHelper.class)) {
            xxl.when(XxlJobHelper::getJobParam).thenReturn("tenantIds=1,2");

            task.retryPendingExceptions();

            xxl.verify(() -> XxlJobHelper.handleFail(anyString()));
        }
        verify(scheduleExceptionOrderService, times(2)).listPending();
        assertNull(TenantContextHolder.getTenantId());
    }
}
