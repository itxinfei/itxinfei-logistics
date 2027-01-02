package com.itxinfei.logistics.task;

import com.itxinfei.logistics.DTO.PickupReminderDTO;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.service.MessageTemplateService;
import com.itxinfei.logistics.service.SmsNotificationService;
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
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 到件提醒任务单测（A-6 /《108》§3.1 · 2027-01-01 多租户缺口修复）。
 *
 * <p>锁死两件事：① 缺 tenantIds 时拒绝执行并 handleFail；② 逐租户绑定
 * {@link TenantContextHolder} 后再出站 Feign——oms 侧 {@code lambdaQuery()} 受拦截器约束，
 * 漏设会回落租户 0 导致每档恒扫空还报「本轮无到件需提醒」。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class OutletReminderJobTest {

    @Mock
    private OrderFeign orderFeign;

    @Mock
    private SmsNotificationService smsNotificationService;

    @Mock
    private MessageTemplateService messageTemplateService;

    @InjectMocks
    private OutletReminderJob task;

    private PickupReminderDTO order() {
        PickupReminderDTO dto = new PickupReminderDTO();
        dto.setOrderId("WD1001");
        dto.setOrderNo("XF20270101001");
        dto.setReceiverPhone("13800000000");
        dto.setPickupCode("8866");
        return dto;
    }

    @Test
    @DisplayName("缺 tenantIds：handleFail 且不发起任何扫描")
    void missingTenantIdsFailsWithoutScan() {
        try (MockedStatic<XxlJobHelper> xxl = mockStatic(XxlJobHelper.class)) {
            xxl.when(XxlJobHelper::getJobParam).thenReturn(null);

            task.runJob();

            xxl.verify(() -> XxlJobHelper.handleFail(anyString()));
            xxl.verify(() -> XxlJobHelper.handleSuccess(anyString()), never());
        }
        verify(orderFeign, never()).remindScan(anyInt(), anyInt());
    }

    @Test
    @DisplayName("逐租户设置上下文：每租户跑满三档，结束后清理")
    void setsTenantPerIterationAndClears() {
        when(orderFeign.remindScan(anyInt(), anyInt())).thenReturn(List.of());
        try (MockedStatic<XxlJobHelper> xxl = mockStatic(XxlJobHelper.class)) {
            xxl.when(XxlJobHelper::getJobParam).thenReturn("tenantIds=1,2");

            List<Long> seen = new ArrayList<>();
            doAnswer(inv -> {
                seen.add(TenantContextHolder.getTenantId());
                return List.<PickupReminderDTO>of();
            }).when(orderFeign).remindScan(anyInt(), anyInt());

            task.runJob();

            // 每个租户依次 7 / 14 / 15 三档，各绑定当轮租户
            assertEquals(List.of(1L, 1L, 1L, 2L, 2L, 2L), seen);
            xxl.verify(() -> XxlJobHelper.handleSuccess(anyString()));
            xxl.verify(() -> XxlJobHelper.handleFail(anyString()), never());
        }
        verify(orderFeign, times(6)).remindScan(anyInt(), eq(200));
        assertNull(TenantContextHolder.getTenantId());
    }

    @Test
    @DisplayName("扫到待提醒件即发短信；空档跳过")
    void sendsSmsForScannedOrders() {
        when(orderFeign.remindScan(anyInt(), anyInt()))
                .thenReturn(List.of(order()))
                .thenReturn(List.of())
                .thenReturn(List.of());
        when(messageTemplateService.renderOrDefault(anyString(), any(), anyString()))
                .thenReturn("内容");
        try (MockedStatic<XxlJobHelper> xxl = mockStatic(XxlJobHelper.class)) {
            xxl.when(XxlJobHelper::getJobParam).thenReturn("tenantIds=1");

            task.runJob();

            xxl.verify(() -> XxlJobHelper.handleSuccess(anyString()));
        }
        verify(orderFeign).remindScan(eq(7), eq(200));
        verify(smsNotificationService).sendSms(eq("13800000000"), anyString());
    }

    @Test
    @DisplayName("单租户失败不拖垮其余租户：其余照跑，且以 handleFail 收口")
    void oneTenantFailureDoesNotAbortOthers() {
        when(orderFeign.remindScan(anyInt(), anyInt()))
                .thenThrow(new IllegalStateException("boom"))
                .thenReturn(List.of());
        try (MockedStatic<XxlJobHelper> xxl = mockStatic(XxlJobHelper.class)) {
            xxl.when(XxlJobHelper::getJobParam).thenReturn("tenantIds=1,2");

            task.runJob();

            xxl.verify(() -> XxlJobHelper.handleFail(anyString()));
        }
        // 租户1 第一档即抛（1 次）→ 该租户剩余两档被跳过；租户2 三档正常扫空（3 次）
        verify(orderFeign, times(4)).remindScan(anyInt(), anyInt());
        assertNull(TenantContextHolder.getTenantId());
    }
}
