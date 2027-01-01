package com.itxinfei.logistics.service.courier;

import com.itxinfei.logistics.DTO.courier.QuotaScanResult;
import com.itxinfei.logistics.entity.courier.CourierProviderConfig;
import com.itxinfei.logistics.mapper.courier.CourierProviderConfigMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 渠道配额扫描（111《111》§SPEC-2.3）：阈值判定边界 + 用满自动停用。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@ExtendWith(MockitoExtension.class)
class CourierQuotaScanServiceTest {

    @Mock
    private CourierProviderConfigMapper providerMapper;

    @InjectMocks
    private CourierQuotaScanService service;

    @Test
    @DisplayName("配额 0（不限）永远不告警")
    void quotaZeroNeverAlerts() {
        assertEquals(QuotaScanResult.Severity.OK,
                CourierQuotaScanService.judge(99999, 0, BigDecimal.valueOf(80)));
    }

    @Test
    @DisplayName("阈值边界：79% OK / 80% WARN / 99% WARN / 100% CRITICAL")
    void thresholdBoundary() {
        BigDecimal line = BigDecimal.valueOf(80);
        assertEquals(QuotaScanResult.Severity.OK, CourierQuotaScanService.judge(79, 100, line));
        assertEquals(QuotaScanResult.Severity.WARN, CourierQuotaScanService.judge(80, 100, line));
        assertEquals(QuotaScanResult.Severity.WARN, CourierQuotaScanService.judge(99, 100, line));
        assertEquals(QuotaScanResult.Severity.CRITICAL, CourierQuotaScanService.judge(100, 100, line));
        assertEquals(QuotaScanResult.Severity.CRITICAL, CourierQuotaScanService.judge(130, 100, line));
    }

    @Test
    @DisplayName("阈值没配默认 80%")
    void defaultThresholdEighty() {
        assertEquals(QuotaScanResult.Severity.WARN, CourierQuotaScanService.judge(80, 100, null));
        assertEquals(QuotaScanResult.Severity.OK, CourierQuotaScanService.judge(79, 100, null));
    }

    @Test
    @DisplayName("用满的渠道被置 enabled=0，未满的只在告警明细里不动库")
    void scanDisablesExhaustedOnly() {
        CourierProviderConfig exhausted = row(1L, "COURIER_100", "快递100", 500, 500);
        CourierProviderConfig warning = row(2L, "CAINIAO", "菜鸟", 85, 100);
        when(providerMapper.selectList(any())).thenReturn(List.of(exhausted, warning));

        QuotaScanResult result = service.scan();

        assertEquals(2, result.getScanned());
        assertEquals(1, result.getDisabled());
        assertEquals(2, result.getAlerts().size());

        ArgumentCaptor<CourierProviderConfig> captor = ArgumentCaptor.forClass(CourierProviderConfig.class);
        verify(providerMapper, times(1)).updateById(captor.capture());
        assertEquals(1L, captor.getValue().getId());
        assertEquals(0, captor.getValue().getEnabled());
    }

    @Test
    @DisplayName("全部未达预警线 → 不告警、不动库")
    void scanQuiet() {
        when(providerMapper.selectList(any())).thenReturn(List.of(row(3L, "LOCAL_RENDER", "本地渲染", 10, 1000)));

        QuotaScanResult result = service.scan();

        assertEquals(1, result.getScanned());
        assertEquals(0, result.getDisabled());
        assertEquals(0, result.getAlerts().size());
        verify(providerMapper, times(0)).updateById(any(CourierProviderConfig.class));
    }

    private CourierProviderConfig row(Long id, String code, String name, int used, int quota) {
        CourierProviderConfig c = new CourierProviderConfig();
        c.setId(id);
        c.setCode(code);
        c.setName(name);
        c.setEnabled(1);
        c.setUsedQuota(used);
        c.setMonthlyQuota(quota);
        c.setAlertThreshold(BigDecimal.valueOf(80));
        return c;
    }
}
