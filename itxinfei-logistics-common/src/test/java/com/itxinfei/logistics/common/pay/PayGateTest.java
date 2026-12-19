package com.itxinfei.logistics.common.pay;

import com.itxinfei.logistics.common.config.dynamic.DynamicConfigService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 支付闸门唯一口径（PAY-004 / PAY-005）：开关默认关闭、读取失败降级关闭、「预付且未付」判定矩阵。
 */
public class PayGateTest {

    @Test
    @DisplayName("开关：服务缺失按关闭；动态参数返回 true 才开启")
    public void enabledFlag() {
        assertFalse(PayGate.isEnabled(null));
        DynamicConfigService config = mock(DynamicConfigService.class);
        when(config.getBoolean("pay.gate.enabled", false)).thenReturn(false);
        assertFalse(PayGate.isEnabled(config));
        when(config.getBoolean("pay.gate.enabled", false)).thenReturn(true);
        assertTrue(PayGate.isEnabled(config));
    }

    @Test
    @DisplayName("R1 dispatch 开关独立：默认 false，只认 pay.gate.dispatch-enabled，与 C1 互不影响")
    public void dispatchEnabledFlag_isIndependent() {
        assertFalse(PayGate.isDispatchEnabled(null));
        DynamicConfigService config = mock(DynamicConfigService.class);
        // 只开 C1：dispatch 闸门仍关闭
        when(config.getBoolean("pay.gate.enabled", false)).thenReturn(true);
        when(config.getBoolean("pay.gate.dispatch-enabled", false)).thenReturn(false);
        assertFalse(PayGate.isDispatchEnabled(config));
        assertTrue(PayGate.isEnabled(config));
        // 只开 R1：C1 闸门仍关闭
        when(config.getBoolean("pay.gate.enabled", false)).thenReturn(false);
        when(config.getBoolean("pay.gate.dispatch-enabled", false)).thenReturn(true);
        assertTrue(PayGate.isDispatchEnabled(config));
        assertFalse(PayGate.isEnabled(config));
    }

    @Test
    @DisplayName("开关：读取抛异常时按关闭处理，不向上传播")
    public void enabledFlag_swallowsException() {
        DynamicConfigService config = mock(DynamicConfigService.class);
        when(config.getBoolean("pay.gate.enabled", false)).thenThrow(new RuntimeException("sys_config unavailable"));
        assertFalse(PayGate.isEnabled(config));
    }

    @Test
    @DisplayName("默认额度（N2 5 万）：无服务/无键回落常量，配置优先，非法值回落")
    public void defaultCreditAmountFallback() {
        assertEquals(0, PayGate.DEFAULT_CREDIT_AMOUNT.compareTo(PayGate.defaultCreditAmount(null)));

        DynamicConfigService config = mock(DynamicConfigService.class);
        when(config.get("credit.default-amount")).thenReturn(null);
        assertEquals(0, new BigDecimal("50000").compareTo(PayGate.defaultCreditAmount(config)));
        when(config.get("credit.default-amount")).thenReturn("8000");
        assertEquals(0, new BigDecimal("8000").compareTo(PayGate.defaultCreditAmount(config)));
        when(config.get("credit.default-amount")).thenReturn("-1");
        assertEquals(0, new BigDecimal("50000").compareTo(PayGate.defaultCreditAmount(config)));
        when(config.get("credit.default-amount")).thenThrow(new RuntimeException("db down"));
        assertEquals(0, new BigDecimal("50000").compareTo(PayGate.defaultCreditAmount(config)));
    }

    @Test
    @DisplayName("默认账期（N2 30 天）：无服务回落常量，配置优先，<=0 回落")
    public void defaultTermDaysFallback() {
        assertEquals(30, PayGate.defaultTermDays(null));

        DynamicConfigService config = mock(DynamicConfigService.class);
        when(config.getInt("credit.default-term-days", 30)).thenReturn(45);
        assertEquals(45, PayGate.defaultTermDays(config));
        when(config.getInt("credit.default-term-days", 30)).thenReturn(0);
        assertEquals(30, PayGate.defaultTermDays(config));
        when(config.getInt("credit.default-term-days", 30)).thenThrow(new RuntimeException("db down"));
        assertEquals(30, PayGate.defaultTermDays(config));
    }

    @Test
    @DisplayName("预付且未付：付款方式 1/null 且支付状态非已支付（1/3/null）才拦截")
    public void unpaidPrepaidMatrix() {
        assertTrue(PayGate.isUnpaidPrepaid(1, 1), "预结 + 未付 → 拦");
        assertTrue(PayGate.isUnpaidPrepaid(1, 3), "预结 + 已退款 → 拦");
        assertTrue(PayGate.isUnpaidPrepaid(1, null), "预结 + 状态未知 → 从严拦");
        assertTrue(PayGate.isUnpaidPrepaid(null, 1), "付款方式缺省按预付 → 拦");
        assertFalse(PayGate.isUnpaidPrepaid(1, 2), "预结 + 已付 → 放行");
        assertFalse(PayGate.isUnpaidPrepaid(null, 2), "付款方式缺省但已付 → 放行");
        assertFalse(PayGate.isUnpaidPrepaid(2, 1), "到付/签约月结未付 → 放行");
        assertFalse(PayGate.isUnpaidPrepaid(2, null), "到付/签约月结状态未知 → 放行");
    }
}
