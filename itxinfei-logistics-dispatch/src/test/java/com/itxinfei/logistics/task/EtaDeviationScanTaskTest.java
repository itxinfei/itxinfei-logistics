package com.itxinfei.logistics.task;

import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.NettyAlarmFeign;
import com.itxinfei.logistics.feign.TransportTaskFeign;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * ETA 偏离扫描任务单测（《79》卡 H-2 / DSP-05）。
 *
 * <p>锁的核心是「跨租户扫描必须逐条绑定」：work 侧用 {@code @InterceptorIgnore} 取全量候选，
 * dispatch 若不下发租户，netty 的 {@code iot_alarm_record.tenant_id} 会落成解析器回落值 0
 * （dev 库实测已有 10 行 tenant_id=0 的脏数据即此类）。因此断言三点：
 * ① 每次调 netty 时线程上下文 = 该行租户；② 缺租户标识的行直接跳过、不计入落库；
 * ③ 无论成功/失败/结束，{@link TenantContextHolder} 必须清空（线程复用会串租户）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-02
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("ETA 偏离扫描")
class EtaDeviationScanTaskTest {

    @Mock
    private TransportTaskFeign transportTaskFeign;

    @Mock
    private NettyAlarmFeign nettyAlarmFeign;

    @InjectMocks
    private EtaDeviationScanTask task;

    private static Map<String, Object> row(long taskId, Long tenantId) {
        Map<String, Object> row = new HashMap<>(8);
        row.put("taskId", taskId);
        if (tenantId != null) {
            row.put("tenantId", tenantId);
        }
        row.put("truckId", 9L);
        row.put("delayMinutes", 70L);
        return row;
    }

    private static Result inserted(boolean inserted) {
        return new Result().put("code", 0).put("data", inserted);
    }

    @Test
    @DisplayName("逐条绑定租户：调 netty 时上下文=该行租户，轮末清空")
    void bindsTenantPerRowAndClears() {
        when(transportTaskFeign.etaOverdue(anyLong(), anyInt()))
                .thenReturn(List.of(row(1L, 1L), row(2L, 2L)));
        List<Long> seen = new ArrayList<>();
        try (MockedStatic<XxlJobHelper> xxl = mockStatic(XxlJobHelper.class)) {
            doAnswer(inv -> {
                seen.add(TenantContextHolder.getTenantId());
                return inserted(true);
            }).when(nettyAlarmFeign).etaDeviation(any(), any(), any(), any());

            task.runJob();

            assertEquals(List.of(1L, 2L), seen);
            xxl.verify(() -> XxlJobHelper.handleSuccess(anyString()));
            xxl.verify(() -> XxlJobHelper.handleFail(anyString()), never());
        }
        assertNull(TenantContextHolder.getTenantId());
    }

    @Test
    @DisplayName("缺租户标识的行跳过且计入失败：不让脏租户落库")
    void missingTenantRowSkipped() {
        when(transportTaskFeign.etaOverdue(anyLong(), anyInt()))
                .thenReturn(List.of(row(3L, null), row(4L, 1L)));
        List<Long> seen = new ArrayList<>();
        try (MockedStatic<XxlJobHelper> xxl = mockStatic(XxlJobHelper.class)) {
            doAnswer(inv -> {
                seen.add(TenantContextHolder.getTenantId());
                return inserted(true);
            }).when(nettyAlarmFeign).etaDeviation(any(), any(), any(), any());

            task.runJob();

            assertEquals(List.of(1L), seen);
            verify(nettyAlarmFeign, times(1)).etaDeviation(any(), any(), any(), any());
            xxl.verify(() -> XxlJobHelper.handleFail(anyString()));
        }
        assertNull(TenantContextHolder.getTenantId());
    }

    @Test
    @DisplayName("单条落库异常不拖垮其余行，且上下文照样清空")
    void oneRowFailureDoesNotAbortOthers() {
        when(transportTaskFeign.etaOverdue(anyLong(), anyInt()))
                .thenReturn(List.of(row(5L, 1L), row(6L, 1L)));
        List<Long> seen = new ArrayList<>();
        try (MockedStatic<XxlJobHelper> xxl = mockStatic(XxlJobHelper.class)) {
            doThrow(new IllegalStateException("boom"))
                    .when(nettyAlarmFeign).etaDeviation(eq(5L), any(), any(), any());
            doAnswer(inv -> {
                seen.add(TenantContextHolder.getTenantId());
                return inserted(true);
            }).when(nettyAlarmFeign).etaDeviation(eq(6L), any(), any(), any());

            task.runJob();

            assertEquals(List.of(1L), seen);
            verify(nettyAlarmFeign, times(2)).etaDeviation(any(), any(), any(), any());
            xxl.verify(() -> XxlJobHelper.handleFail(anyString()));
        }
        assertNull(TenantContextHolder.getTenantId());
    }
}
