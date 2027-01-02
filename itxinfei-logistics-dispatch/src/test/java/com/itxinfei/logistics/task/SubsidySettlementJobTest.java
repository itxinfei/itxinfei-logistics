package com.itxinfei.logistics.task;

import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.NotifyFeign;
import com.itxinfei.logistics.feign.SubsidySettlementFeign;
import com.xxl.job.core.context.XxlJobHelper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 补贴月结任务单测（111《111》§SPEC-3.2）。
 *
 * <p>锁的核心是「站内信必须逐租户投递」：{@code sys_notify_record} 是多租户表，不带上下文投递会按
 * 解析器回落值补 tenant_id=0，该租户财务的收件箱查询同样带 tenant_id 条件，消息等于没发；
 * 绑了某一个租户又会把别租户的结算结果发出去（越权）。因此断言三点：
 * ① 每次 pushToRole 时线程上下文 = 对应租户；② 通知正文只含本租户结果（成功/失败各一条）；
 * ③ 无论成败结束，{@link TenantContextHolder} 必须清空（线程复用会串租户）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-02
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("补贴月结")
class SubsidySettlementJobTest {

    @Mock
    private SubsidySettlementFeign subsidySettlementFeign;

    @Mock
    private NotifyFeign notifyFeign;

    @InjectMocks
    private SubsidySettlementJob job;

    @BeforeEach
    void setUp() {
        // @Value 字段在纯 Mockito 下不会注入，这里手动给默认角色（与生产默认值一致）
        ReflectionTestUtils.setField(job, "noticeRoleCodes", "FINANCE");
    }

    private static Result ok() {
        return new Result().put("code", 0).put("data", "done");
    }

    private static Result fail(String msg) {
        return new Result().put("code", 500).put("msg", msg);
    }

    @Test
    @DisplayName("逐租户投递：每次 pushToRole 的上下文=对应租户，成功/失败各一条，轮末清空")
    void notifiesPerTenantWithContext() {
        when(subsidySettlementFeign.calculate(any())).thenReturn(ok(), fail("余额不足"));
        List<Long> seen = new ArrayList<>();
        List<String> nodes = new ArrayList<>();
        List<String> titles = new ArrayList<>();
        doAnswer(inv -> {
            seen.add(TenantContextHolder.getTenantId());
            nodes.add(inv.getArgument(4));
            titles.add(inv.getArgument(5));
            return 1;
        }).when(notifyFeign).pushToRole(any(), any(), any(), any(), any(), any(), any(), any());

        try (MockedStatic<XxlJobHelper> xxl = mockStatic(XxlJobHelper.class)) {
            xxl.when(XxlJobHelper::getJobParam).thenReturn("tenantIds=1,2&month=2026-11");

            job.runJob();

            assertEquals(List.of(1L, 2L), seen);
            assertEquals(List.of("monthly", "monthly-fail"), nodes);
            assertTrue(titles.get(0).contains("已完成"));
            assertTrue(titles.get(1).contains("失败"));
            verify(notifyFeign, times(2)).pushToRole(any(), any(), any(), any(), any(), any(), any(), any());
            // 有租户失败 → 整任务失败，但通知照发
            xxl.verify(() -> XxlJobHelper.handleFail(anyString()));
            xxl.verify(() -> XxlJobHelper.handleSuccess(anyString()), never());
        }
        assertNull(TenantContextHolder.getTenantId());
    }

    @Test
    @DisplayName("全部成功：每租户一条成功通知，任务成功")
    void allSuccessNotifiesEveryTenant() {
        when(subsidySettlementFeign.calculate(any())).thenReturn(ok(), ok());
        List<Long> seen = new ArrayList<>();
        List<String> nodes = new ArrayList<>();
        doAnswer(inv -> {
            seen.add(TenantContextHolder.getTenantId());
            nodes.add(inv.getArgument(4));
            return 1;
        }).when(notifyFeign).pushToRole(any(), any(), any(), any(), any(), any(), any(), any());

        try (MockedStatic<XxlJobHelper> xxl = mockStatic(XxlJobHelper.class)) {
            xxl.when(XxlJobHelper::getJobParam).thenReturn("tenantIds=1,2");

            job.runJob();

            assertEquals(List.of(1L, 2L), seen);
            assertEquals(List.of("monthly", "monthly"), nodes);
            xxl.verify(() -> XxlJobHelper.handleSuccess(anyString()));
            xxl.verify(() -> XxlJobHelper.handleFail(anyString()), never());
        }
        assertNull(TenantContextHolder.getTenantId());
    }

    @Test
    @DisplayName("缺 tenantIds：拒绝执行且不发通知")
    void missingTenantIdsSkipsNotify() {
        try (MockedStatic<XxlJobHelper> xxl = mockStatic(XxlJobHelper.class)) {
            xxl.when(XxlJobHelper::getJobParam).thenReturn("month=2026-11");

            job.runJob();

            xxl.verify(() -> XxlJobHelper.handleFail(anyString()));
            verify(notifyFeign, never()).pushToRole(any(), any(), any(), any(), any(), any(), any(), any());
        }
        assertNull(TenantContextHolder.getTenantId());
    }
}
