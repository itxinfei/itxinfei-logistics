package com.itxinfei.logistics.service.carrier.impl;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link XfCarrierServiceImpl#admissionAllowed} 运力池准入口径验证（FEAT-007）。
 *
 * <p>调度池只允许「合作中 + 许可证未过期」的承运商；未登记（null）不拦截，合同到期不参与判定。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-20
 */
class XfCarrierAdmissionTest {

    private final LocalDate today = LocalDate.of(2026, 12, 20);

    /** 许可证未登记 → 放行（历史数据缺失不能一刀切禁派） */
    @Test
    void blankLicenseAllowed() {
        assertTrue(XfCarrierServiceImpl.admissionAllowed(null, today));
    }

    /** 今日到期 → 禁入（Q-X87：当日即过期，与派车侧 Q-X37 口径一致） */
    @Test
    void expireTodayDenied() {
        assertFalse(XfCarrierServiceImpl.admissionAllowed(today, today));
    }

    /** 未来到期 → 放行 */
    @Test
    void futureExpiryAllowed() {
        assertTrue(XfCarrierServiceImpl.admissionAllowed(LocalDate.of(2027, 6, 30), today));
    }

    /** 已过期 → 禁入运力池 */
    @Test
    void expiredDenied() {
        assertFalse(XfCarrierServiceImpl.admissionAllowed(LocalDate.of(2026, 12, 19), today));
        assertFalse(XfCarrierServiceImpl.admissionAllowed(LocalDate.of(2020, 1, 1), today));
    }

    /** 基准日为空（异常入参）时保守放行，由调用方保证传入当日 */
    @Test
    void nullTodayAllowed() {
        assertTrue(XfCarrierServiceImpl.admissionAllowed(LocalDate.of(2020, 1, 1), null));
    }
}
