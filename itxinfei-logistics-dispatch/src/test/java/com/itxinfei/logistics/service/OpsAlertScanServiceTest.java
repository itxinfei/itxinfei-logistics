package com.itxinfei.logistics.service;

import com.itxinfei.logistics.DTO.ops.OpsAlert;
import com.itxinfei.logistics.DTO.ops.OpsAlertScanResult;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.config.OpsAlertProperties;
import com.itxinfei.logistics.mapper.OpsAlertScanMapper;
import com.itxinfei.logistics.utils.QueueStatsTransport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 运维告警扫描判定单测（MON-03）。
 *
 * <p>不打桩静态方法与 broker：队列数据通过 {@link QueueStatsTransport} 注入固定 JSON，
 * 数据库计数通过 {@link OpsAlertScanMapper} mock；磁盘项在用例里一律关闭，避免不同机器差异。
 * 三张待发箱/补偿表的租户条件由 MyBatis 拦截器按线程租户追加，故 Mapper 方法不带租户参数
 * （{@code event_outbox} 例外，仍显式传租户）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
class OpsAlertScanServiceTest {

    private static final long TENANT_ID = 1L;

    private OpsAlertScanMapper mapper;
    private QueueStatsTransport transport;
    private OpsAlertProperties properties;
    private OpsAlertScanService service;

    @BeforeEach
    void setUp() {
        mapper = mock(OpsAlertScanMapper.class);
        transport = mock(QueueStatsTransport.class);
        properties = new OpsAlertProperties();
        properties.setDiskUsagePercent(0);
        properties.setQueueReadyThreshold(200);
        properties.setOutboxStuckHours(6);
        service = new OpsAlertScanService(mapper, transport, properties);
    }

    @AfterEach
    void tearDown() {
        TenantContextHolder.clear();
    }

    @Test
    @DisplayName("无人消费但有积压：出 MQ_NO_CONSUMER 告警")
    void noConsumerWithBacklogProducesAlert() {
        when(transport.get(anyString(), anyString(), anyInt())).thenReturn("""
                [{"name":"xinfei.queue.orders.trade.update.Status","state":"running",
                  "messages_ready":5,"messages_unacknowledged":0,"consumers":0}]
                """);
        mockNoDbFailure();

        OpsAlertScanResult result = service.scan(TENANT_ID);

        assertEquals(1, result.scannedQueues());
        assertTrue(hasCategory(result.alerts(), "MQ_NO_CONSUMER"));
        OpsAlert alert = findCategory(result.alerts(), "MQ_NO_CONSUMER");
        assertEquals(OpsAlert.SEVERITY_WARN, alert.severity());
        assertTrue(alert.content().contains("xinfei.queue.orders.trade.update.Status"));
    }

    @Test
    @DisplayName("积压达阈值：出 MQ_BACKLOG 告警")
    void backlogOverThresholdProducesAlert() {
        when(transport.get(anyString(), anyString(), anyInt())).thenReturn("""
                [{"name":"xinfei.oms.queue.order.delivered","state":"running",
                  "messages_ready":150,"messages_unacknowledged":60,"consumers":2}]
                """);
        mockNoDbFailure();

        OpsAlertScanResult result = service.scan(TENANT_ID);

        assertTrue(hasCategory(result.alerts(), "MQ_BACKLOG"));
        OpsAlert alert = findCategory(result.alerts(), "MQ_BACKLOG");
        assertTrue(alert.content().contains("210"), "正文应带积压合计 210");
    }

    @Test
    @DisplayName("三类待发箱发送失败：合并一条 CRITICAL")
    void outboxFailedProducesCriticalAlert() {
        when(transport.get(anyString(), anyString(), anyInt())).thenReturn("[]");
        when(mapper.countSettlementOutboxFailed()).thenReturn(2L);
        when(mapper.countOutletStockOutboxFailed()).thenReturn(1L);
        when(mapper.countEventOutboxFailed(anyLong())).thenReturn(3L);
        when(mapper.countSignCompensationFailed()).thenReturn(0L);

        OpsAlertScanResult result = service.scan(TENANT_ID);

        assertTrue(hasCategory(result.alerts(), "OUTBOX_FAILED"));
        OpsAlert alert = findCategory(result.alerts(), "OUTBOX_FAILED");
        assertEquals(OpsAlert.SEVERITY_CRITICAL, alert.severity());
        assertTrue(alert.content().contains("结算待发箱失败：2"));
        assertTrue(alert.content().contains("领域事件待发箱失败：3"));
        assertFalse(hasCategory(result.alerts(), "OUTBOX_STUCK"));
    }

    @Test
    @DisplayName("签收回调补偿失败待人工：CRITICAL")
    void signCompensationFailedProducesCritical() {
        when(transport.get(anyString(), anyString(), anyInt())).thenReturn("[]");
        when(mapper.countSignCompensationFailed()).thenReturn(1L);

        OpsAlertScanResult result = service.scan(TENANT_ID);

        OpsAlert alert = findCategory(result.alerts(), "SIGN_COMPENSATION_FAILED");
        assertEquals(OpsAlert.SEVERITY_CRITICAL, alert.severity());
        assertTrue(alert.content().contains("共 1 条"));
    }

    @Test
    @DisplayName("待发箱卡住：OUTBOX_STUCK 按配置小时数统计")
    void stuckOutboxProducesWarn() {
        when(transport.get(anyString(), anyString(), anyInt())).thenReturn("[]");
        when(mapper.countSettlementOutboxStuck(6)).thenReturn(4L);

        OpsAlertScanResult result = service.scan(TENANT_ID);

        assertTrue(hasCategory(result.alerts(), "OUTBOX_STUCK"));
        assertEquals(OpsAlert.SEVERITY_WARN, findCategory(result.alerts(), "OUTBOX_STUCK").severity());
        verify(mapper).countSettlementOutboxStuck(6);
    }

    @Test
    @DisplayName("管理接口不可达：只出一条 WARN，不吞掉待发箱 CRITICAL")
    void probeFailureKeepsOtherChecks() {
        when(transport.get(anyString(), anyString(), anyInt()))
                .thenThrow(new IllegalStateException("RabbitMQ 管理接口返回 HTTP 401"));
        when(mapper.countSettlementOutboxFailed()).thenReturn(1L);

        OpsAlertScanResult result = service.scan(TENANT_ID);

        assertEquals(0, result.scannedQueues());
        assertTrue(hasCategory(result.alerts(), "MQ_PROBE_FAILED"));
        assertTrue(hasCategory(result.alerts(), "OUTBOX_FAILED"));
    }

    @Test
    @DisplayName("全部正常：零告警")
    void healthyTenantProducesNoAlert() {
        when(transport.get(anyString(), anyString(), anyInt())).thenReturn("""
                [{"name":"xinfei.queue.orders.delivered","state":"running",
                  "messages_ready":0,"messages_unacknowledged":0,"consumers":1}]
                """);
        mockNoDbFailure();

        OpsAlertScanResult result = service.scan(TENANT_ID);

        assertEquals(1, result.scannedQueues());
        assertEquals(0, result.alertCount());
    }

    @Test
    @DisplayName("扫描内绑定租户、结束后恢复原上下文（拦截器依赖线程租户）")
    void tenantContextBoundAndRestored() {
        when(transport.get(anyString(), anyString(), anyInt())).thenReturn("[]");
        mockNoDbFailure();

        service.scan(TENANT_ID);
        // 调用前无线程上下文 → 结束后必须清空，避免污染同线程后续任务
        assertNull(TenantContextHolder.getTenantId());

        TenantContextHolder.setTenantId(9L);
        service.scan(TENANT_ID);
        assertEquals(9L, TenantContextHolder.getTenantId().longValue(), "应恢复为调用前的租户 9");
    }

    // ------------------------------------------------------------------ 辅助

    /** 数据库计数全部为 0 的默认桩 */
    private void mockNoDbFailure() {
        when(mapper.countSettlementOutboxFailed()).thenReturn(0L);
        when(mapper.countOutletStockOutboxFailed()).thenReturn(0L);
        when(mapper.countEventOutboxFailed(anyLong())).thenReturn(0L);
        when(mapper.countSignCompensationFailed()).thenReturn(0L);
        when(mapper.countSettlementOutboxStuck(6)).thenReturn(0L);
        when(mapper.countOutletStockOutboxStuck(6)).thenReturn(0L);
        when(mapper.countEventOutboxStuck(anyLong(), org.mockito.ArgumentMatchers.eq(6))).thenReturn(0L);
    }

    private boolean hasCategory(List<OpsAlert> alerts, String category) {
        return alerts.stream().anyMatch(a -> category.equals(a.category()));
    }

    private OpsAlert findCategory(List<OpsAlert> alerts, String category) {
        return alerts.stream()
                .filter(a -> category.equals(a.category()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("未命中告警类别 " + category + "，实际：" + alerts));
    }
}
