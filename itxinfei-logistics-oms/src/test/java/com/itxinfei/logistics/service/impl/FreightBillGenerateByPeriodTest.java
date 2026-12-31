package com.itxinfei.logistics.service.impl;

import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.entity.FreightBill;
import com.itxinfei.logistics.service.IFreightBillService;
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
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 应收「按账期批量出账」单测（批 2.2 自动化月结）。
 *
 * <p>手法同 {@link CarrierPayableBillLockServiceImplTest}：清单查询抽为 protected seam
 * 由 spy 覆写，自身代理注入 mock，避开无容器下 MyBatis-Plus 链式 wrapper 依赖。</p>
 */
@DisplayName("应收按账期批量出账（自动化月结）")
class FreightBillGenerateByPeriodTest {

    @Test
    void 逐客户汇总_生成_锁定跳过_异常计失败() {
        FreightBillServiceImpl service = spy(new FreightBillServiceImpl());
        IFreightBillService self = mock(IFreightBillService.class);
        ReflectionTestUtils.setField(service, "self", self);
        doReturn(List.of("C1", "C2", "C3")).when(service).listSettleableCustomerIds(any(), any());

        FreightBill bill = new FreightBill();
        bill.setBillNo("FB1001");
        when(self.generate(eq("C1"), any(), any(), eq(0L), any())).thenReturn(bill);
        // 锁定＝业务拒绝（XfException）→ 计跳过，不算故障
        when(self.generate(eq("C2"), any(), any(), eq(0L), any()))
                .thenThrow(new XfException("账期已锁定", 400));
        when(self.generate(eq("C3"), any(), any(), eq(0L), any()))
                .thenThrow(new RuntimeException("boom"));

        Map<String, Object> summary = service.generateByPeriod("2026-12-01", "2026-12-31", null);

        assertEquals(3, summary.get("scanned"));
        assertEquals(1, summary.get("generated"));
        assertEquals(1, summary.get("skipped"));
        assertEquals(1, summary.get("failed"));
        assertEquals(List.of("FB1001"), summary.get("billNos"));
        assertEquals(1, ((List<?>) summary.get("failures")).size());
        // operatorId 为 null 时按系统操作人 0 处理
        verify(self, times(3)).generate(any(), any(), any(), eq(0L), any());
    }

    @Test
    void 账期起止不合法时拒绝() {
        FreightBillServiceImpl service = spy(new FreightBillServiceImpl());
        assertThrows(IllegalArgumentException.class,
                () -> service.generateByPeriod("2026-12-31", "2026-12-01", null));
    }
}
