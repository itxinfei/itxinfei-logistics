package com.itxinfei.logistics.task;

import com.itxinfei.logistics.common.config.dynamic.DynamicConfigService;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.feign.NotifyFeign;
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
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 百度配额监控任务单测（audit_19 收口 · 2027-01-02）。
 *
 * <p>锁死：达告警线投递站内信前必须绑定配置里的告警租户（{@code baidu.map.quota.alert-tenant-id}），
 * 投递后清理；否则记录落 {@code sys_notify_record.tenant_id=0}，接收人按自己租户查消息列表看不到。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-02
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class BaiduApiQuotaMonitorJobTest {

    private static final String CONFIG_QUOTA = "baidu.map.daily-quota";
    private static final String CONFIG_ALERT_PERCENT = "baidu.map.quota.alert-percent";
    private static final String CONFIG_ALERT_USER = "baidu.map.quota.alert-user-id";
    private static final String CONFIG_ALERT_TENANT = "baidu.map.quota.alert-tenant-id";

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private DynamicConfigService dynamicConfig;

    @Mock
    private NotifyFeign notifyFeign;

    @InjectMocks
    private BaiduApiQuotaMonitorJob job;

    private ValueOperations<String, String> valueOps;

    @BeforeEach
    void setUp() {
        valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(dynamicConfig.getLong(CONFIG_QUOTA, 0L)).thenReturn(100L);
        when(dynamicConfig.getInt(CONFIG_ALERT_PERCENT, 80)).thenReturn(80);
        when(dynamicConfig.getLong(CONFIG_ALERT_USER, 1L)).thenReturn(1L);
        when(dynamicConfig.getLong(CONFIG_ALERT_TENANT, 1L)).thenReturn(1L);
    }

    @Test
    @DisplayName("未达告警线：只记录，不投递也不开闸")
    void belowThresholdDoesNotPush() {
        when(valueOps.get(anyString())).thenReturn("50");
        try (MockedStatic<XxlJobHelper> xxl = mockStatic(XxlJobHelper.class)) {
            job.runJob();

            xxl.verify(() -> XxlJobHelper.handleSuccess(anyString()));
        }
        verify(notifyFeign, never()).push(anyInt(), anyLong(), anyInt(), anyString(), anyLong(),
                anyString(), anyString(), anyString(), anyBoolean());
    }

    @Test
    @DisplayName("达告警线：绑定配置租户投递一条，结束后清理上下文")
    void alertBindsConfiguredTenantAndClears() {
        when(valueOps.get(anyString())).thenReturn("90");
        when(dynamicConfig.getLong(CONFIG_ALERT_TENANT, 1L)).thenReturn(7L);
        List<Long> seen = new ArrayList<>();
        doAnswer(inv -> {
            seen.add(TenantContextHolder.getTenantId());
            return true;
        }).when(notifyFeign).push(anyInt(), anyLong(), anyInt(), anyString(), anyLong(),
                anyString(), anyString(), anyString(), anyBoolean());

        try (MockedStatic<XxlJobHelper> xxl = mockStatic(XxlJobHelper.class)) {
            job.runJob();

            xxl.verify(() -> XxlJobHelper.handleSuccess(anyString()));
        }
        assertEquals(List.of(7L), seen);
        assertNull(TenantContextHolder.getTenantId());
        verify(valueOps).set(eq(BaiduApiQuotaMonitorJob.QUOTA_OPEN_KEY), eq("1"), any());
    }

    @Test
    @DisplayName("未配告警租户时默认取 1，不因缺配置漏投")
    void defaultsToTenantOneWhenUnconfigured() {
        when(valueOps.get(anyString())).thenReturn("90");
        when(dynamicConfig.getLong(CONFIG_ALERT_TENANT, 1L)).thenReturn(1L);
        List<Long> seen = new ArrayList<>();
        doAnswer(inv -> {
            seen.add(TenantContextHolder.getTenantId());
            return true;
        }).when(notifyFeign).push(anyInt(), anyLong(), anyInt(), anyString(), anyLong(),
                anyString(), anyString(), anyString(), anyBoolean());

        try (MockedStatic<XxlJobHelper> xxl = mockStatic(XxlJobHelper.class)) {
            job.runJob();
            xxl.verify(() -> XxlJobHelper.handleSuccess(anyString()));
        }
        assertEquals(List.of(1L), seen);
    }

    @Test
    @DisplayName("未配置日配额：只记录不告警，且不动降级闸")
    void noQuotaConfiguredOnlyLogs() {
        when(dynamicConfig.getLong(CONFIG_QUOTA, 0L)).thenReturn(0L);
        try (MockedStatic<XxlJobHelper> xxl = mockStatic(XxlJobHelper.class)) {
            job.runJob();

            xxl.verify(() -> XxlJobHelper.handleSuccess(anyString()));
        }
        verify(notifyFeign, never()).push(anyInt(), anyLong(), anyInt(), anyString(), anyLong(),
                anyString(), anyString(), anyString(), anyBoolean());
        verify(valueOps, never()).set(anyString(), anyString(), any());
    }

    @Test
    @DisplayName("投递失败不影响降级闸：任务仍成功，且上下文照样清理")
    void notifyFailureKeepsBreakerAndClears() {
        when(valueOps.get(anyString())).thenReturn("95");
        doAnswer(inv -> {
            throw new IllegalStateException("auth down");
        }).when(notifyFeign).push(anyInt(), anyLong(), anyInt(), anyString(), anyLong(),
                anyString(), anyString(), anyString(), anyBoolean());

        try (MockedStatic<XxlJobHelper> xxl = mockStatic(XxlJobHelper.class)) {
            job.runJob();

            xxl.verify(() -> XxlJobHelper.handleSuccess(anyString()));
            xxl.verify(() -> XxlJobHelper.handleFail(anyString()), never());
        }
        verify(valueOps).set(eq(BaiduApiQuotaMonitorJob.QUOTA_OPEN_KEY), eq("1"), any());
        assertNull(TenantContextHolder.getTenantId());
    }
}
