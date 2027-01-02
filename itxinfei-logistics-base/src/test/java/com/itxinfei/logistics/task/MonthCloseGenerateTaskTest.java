package com.itxinfei.logistics.task;

import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.CarrierPayableBillFeign;
import com.itxinfei.logistics.feign.FreightBillFeign;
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

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 自动化月结 Job 单测（批 2.2 · 2027-01-01 多租户缺口修复）。
 *
 * <p>锁死三件事：① 缺 tenantIds 时拒绝执行并 handleFail；② 逐租户绑定
 * {@link TenantContextHolder} 后再走出站 Feign（oms 侧结算单/应付行查询受拦截器约束）；
 * ③ 账期两种写法与非法值口径。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class MonthCloseGenerateTaskTest {

    @Mock
    private FreightBillFeign freightBillFeign;

    @Mock
    private CarrierPayableBillFeign carrierPayableBillFeign;

    @InjectMocks
    private MonthCloseGenerateTask task;

    @Test
    @DisplayName("缺 tenantIds：handleFail 且不触发任何出账")
    void missingTenantIdsFailsWithoutBilling() {
        try (MockedStatic<XxlJobHelper> xxl = mockStatic(XxlJobHelper.class)) {
            xxl.when(XxlJobHelper::getJobParam).thenReturn("");

            task.runJob();

            xxl.verify(() -> XxlJobHelper.handleFail(anyString()));
            xxl.verify(() -> XxlJobHelper.handleSuccess(anyString()), never());
        }
        verify(freightBillFeign, never()).generateByPeriod(anyString(), anyString());
        verify(carrierPayableBillFeign, never()).generateByPeriod(anyString(), anyString());
    }

    @Test
    @DisplayName("逐租户设置上下文：每租户跑满应收+应付，结束后清理")
    void setsTenantPerIterationAndClears() {
        List<Long> seen = new ArrayList<>();
        doAnswer(inv -> {
            seen.add(TenantContextHolder.getTenantId());
            return Result.ok();
        }).when(freightBillFeign).generateByPeriod(anyString(), anyString());
        doAnswer(inv -> {
            seen.add(TenantContextHolder.getTenantId());
            return Result.ok();
        }).when(carrierPayableBillFeign).generateByPeriod(anyString(), anyString());
        try (MockedStatic<XxlJobHelper> xxl = mockStatic(XxlJobHelper.class)) {
            xxl.when(XxlJobHelper::getJobParam).thenReturn("tenantIds=1,2\nperiod=2026-12");

            task.runJob();

            // 每个租户先应收后应付，各绑定当轮租户
            assertEquals(List.of(1L, 1L, 2L, 2L), seen);
            xxl.verify(() -> XxlJobHelper.handleSuccess(anyString()));
            xxl.verify(() -> XxlJobHelper.handleFail(anyString()), never());
        }
        verify(freightBillFeign, times(2)).generateByPeriod(anyString(), anyString());
        verify(carrierPayableBillFeign, times(2)).generateByPeriod(anyString(), anyString());
        assertNull(TenantContextHolder.getTenantId());
    }

    @Test
    @DisplayName("账期解析：period=、整串、缺省补上月、非法报 null")
    void resolvePeriodVariants() {
        assertEquals(YearMonth.of(2026, 12), task.resolvePeriod("period=2026-12"));
        assertEquals(YearMonth.of(2026, 12), task.resolvePeriod("2026-12"));
        assertEquals(YearMonth.now().minusMonths(1), task.resolvePeriod(null));
        assertEquals(YearMonth.now().minusMonths(1), task.resolvePeriod("   "));
        assertTrue(task.resolvePeriod("abc") == null);
        assertTrue(task.resolvePeriod("2026-13-01") == null);
    }

    @Test
    @DisplayName("一侧失败仍要跑另一侧：应收失败、应付照常触发，整轮 handleFail")
    void oneSideFailureStillCallsTheOther() {
        when(freightBillFeign.generateByPeriod(anyString(), anyString()))
                .thenReturn(Result.error("结算单被锁定期占用"));
        when(carrierPayableBillFeign.generateByPeriod(anyString(), anyString())).thenReturn(Result.ok());
        try (MockedStatic<XxlJobHelper> xxl = mockStatic(XxlJobHelper.class)) {
            xxl.when(XxlJobHelper::getJobParam).thenReturn("tenantIds=1\nperiod=2026-12");

            task.runJob();

            xxl.verify(() -> XxlJobHelper.handleFail(anyString()));
            xxl.verify(() -> XxlJobHelper.handleSuccess(anyString()), never());
        }
        verify(freightBillFeign).generateByPeriod(anyString(), anyString());
        verify(carrierPayableBillFeign).generateByPeriod(anyString(), anyString());
    }
}
