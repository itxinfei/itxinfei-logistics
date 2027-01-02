package com.itxinfei.logistics.task;

import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.service.IReassignHandoverService;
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

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 改派宽限扫描任务单测（《85》批 16 第 9 步 · 租户缺口修复）。
 *
 * <p>两类断言：① {@link ReassignGraceScanTask#parseTenantIds} 纯函数口径；
 * ② {@code scan()} 主流程必须逐租户设置 {@link TenantContextHolder} ——
 * Job 线程没有请求头，漏设会回落租户 0，而 dev 库 work_task_transport 全部行 tenant_id=1，
 * 带 0 扫必然恒空（本轮缺陷根因，故主流程一并锁死）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ReassignGraceScanTaskTest {

    @Mock
    private IReassignHandoverService reassignHandoverService;

    @InjectMocks
    private ReassignGraceScanTask task;

    // ---------- parseTenantIds 纯函数 ----------

    @Test
    @DisplayName("单个租户")
    void singleTenant() {
        assertEquals(List.of(1L), ReassignGraceScanTask.parseTenantIds("tenantIds=1"));
    }

    @Test
    @DisplayName("多租户逗号分隔，允许空格；去重且保持顺序")
    void multipleTenantsDedupedInOrder() {
        assertEquals(List.of(1L, 2L, 3L),
                ReassignGraceScanTask.parseTenantIds("tenantIds=1, 2,3,2"));
    }

    @Test
    @DisplayName("与 limit 混排时只取本段（tenantIds 段不含换行/limit）")
    void parsesAlongsideLimit() {
        assertEquals(List.of(1L, 2L), ReassignGraceScanTask.parseTenantIds("tenantIds=1,2\nlimit=200"));
        assertEquals(List.of(1L), ReassignGraceScanTask.parseTenantIds("limit=200 tenantIds=1"));
    }

    @Test
    @DisplayName("非法项（0、负数）忽略，不阻断合法项")
    void invalidPartsIgnored() {
        assertEquals(List.of(5L), ReassignGraceScanTask.parseTenantIds("tenantIds=0,-1,5"));
        assertEquals(List.of(1L), ReassignGraceScanTask.parseTenantIds("tenantIds=1,x,9"));
    }

    @Test
    @DisplayName("缺参 / 空串 / 无 tenantIds 一律视为缺失（Job 会拒绝执行）")
    void missingParamRejected() {
        assertTrue(ReassignGraceScanTask.parseTenantIds(null).isEmpty());
        assertTrue(ReassignGraceScanTask.parseTenantIds("").isEmpty());
        assertTrue(ReassignGraceScanTask.parseTenantIds("   ").isEmpty());
        assertTrue(ReassignGraceScanTask.parseTenantIds("limit=200").isEmpty());
    }

    // ---------- scan() 主流程 ----------

    @Test
    @DisplayName("缺 tenantIds：handleFail 且不触发任何扫描（拒绝带租户 0 执行）")
    void missingTenantIdsFailsWithoutScan() {
        when(reassignHandoverService.handoverOverdue(any())).thenReturn(0);
        try (MockedStatic<XxlJobHelper> xxl = mockStatic(XxlJobHelper.class)) {
            xxl.when(XxlJobHelper::getJobParam).thenReturn("limit=200");

            task.scan();

            xxl.verify(() -> XxlJobHelper.handleFail(anyString()));
            xxl.verify(() -> XxlJobHelper.handleSuccess(anyString()), never());
        }
        verify(reassignHandoverService, never()).handoverOverdue(any());
    }

    @Test
    @DisplayName("逐租户设置上下文：每个租户各扫一次，结束后清理，避免线程复用串租户")
    void setsTenantPerIterationAndClears() {
        when(reassignHandoverService.handoverOverdue(anyInt())).thenReturn(1);
        try (MockedStatic<XxlJobHelper> xxl = mockStatic(XxlJobHelper.class)) {
            xxl.when(XxlJobHelper::getJobParam).thenReturn("tenantIds=1,2\nlimit=200");

            List<Long> seen = new java.util.ArrayList<>();
            // 借服务调用捕获当轮上下文值
            org.mockito.Mockito.doAnswer(inv -> {
                seen.add(TenantContextHolder.getTenantId());
                return 1;
            }).when(reassignHandoverService).handoverOverdue(anyInt());

            task.scan();

            assertEquals(List.of(1L, 2L), seen);
            xxl.verify(() -> XxlJobHelper.handleSuccess(anyString()));
            xxl.verify(() -> XxlJobHelper.handleFail(anyString()), never());
        }
        verify(reassignHandoverService, times(2)).handoverOverdue(eq(200));
        assertNull(TenantContextHolder.getTenantId());
    }

    @Test
    @DisplayName("单租户异常不拖垮整轮：其余租户照扫，且以 handleFail 收口")
    void oneTenantFailureDoesNotAbortOthers() {
        when(reassignHandoverService.handoverOverdue(any()))
                .thenThrow(new IllegalStateException("boom"))
                .thenReturn(2);
        try (MockedStatic<XxlJobHelper> xxl = mockStatic(XxlJobHelper.class)) {
            xxl.when(XxlJobHelper::getJobParam).thenReturn("tenantIds=1,2");

            task.scan();

            xxl.verify(() -> XxlJobHelper.handleFail(anyString()));
        }
        verify(reassignHandoverService, times(2)).handoverOverdue(any());
    }
}
