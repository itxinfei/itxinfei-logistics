package com.itxinfei.logistics.service.impl;

import com.itxinfei.logistics.entity.CarrierPayableBill;
import com.itxinfei.logistics.service.ICarrierPayableBillService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

/**
 * 应付「按账期批量出账」单测（批 2.2 自动化月结）。
 *
 * <p>手法同 {@link FreightBillGenerateByPeriodTest}：清单与幂等查询抽为 protected seam。</p>
 */
@DisplayName("应付按账期批量出账（自动化月结）")
class CarrierPayableBillGenerateByPeriodTest {

    @Test
    void 已存在计跳过_其余生成_异常计失败() {
        CarrierPayableBillServiceImpl service = spy(new CarrierPayableBillServiceImpl());
        ICarrierPayableBillService self = mock(ICarrierPayableBillService.class);
        ReflectionTestUtils.setField(service, "self", self);
        doReturn(List.of(1L, 2L, 3L)).when(service).listSettleableCarrierIds(any());

        // 1 号：已有账单（幂等）→ 跳过；2 号：新建；3 号：异常
        CarrierPayableBill existed = new CarrierPayableBill();
        existed.setId(9L);
        existed.setBillNo("PB9");
        existed.setPeriodMonth("2026-12");
        doReturn(existed).when(service).findExistingBill(eq(1L), any());
        doReturn(null).when(service).findExistingBill(eq(2L), any());
        doReturn(null).when(service).findExistingBill(eq(3L), any());

        CarrierPayableBill created = new CarrierPayableBill();
        created.setId(10L);
        created.setBillNo("PB10");
        created.setPeriodMonth("2026-12");
        when(self.generate(eq(2L), eq("2026-12"), eq(0L))).thenReturn(created);
        when(self.generate(eq(3L), eq("2026-12"), eq(0L))).thenThrow(new RuntimeException("boom"));

        Map<String, Object> summary = service.generateByPeriod("2026-12-01", "2026-12-31", null);

        assertEquals("2026-12", summary.get("periodMonth"));
        assertEquals(3, summary.get("scanned"));
        assertEquals(1, summary.get("generated"));
        assertEquals(1, summary.get("skipped"));
        assertEquals(1, summary.get("failed"));
        assertEquals(List.of("PB10"), summary.get("billNos"));
        assertEquals(1, ((List<?>) summary.get("failures")).size());
    }

    @Test
    void 跨月账期拒绝() {
        CarrierPayableBillServiceImpl service = spy(new CarrierPayableBillServiceImpl());
        assertThrows(IllegalArgumentException.class,
                () -> service.generateByPeriod("2026-11-30", "2026-12-01", null));
    }
}
