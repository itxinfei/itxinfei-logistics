package com.itxinfei.logistics.service.impl;

import com.itxinfei.logistics.entity.Order;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * ORD-03 运费明细（规则计价分支）单测：明细合计必须等于 amount，续重取整与 calcFee 一致。
 */
class OrderPriceDetailTest {

    @Test
    @DisplayName("1kg 以内：首重 1kg ¥20，续重 0kg，明细合计 20")
    void testFirstWeightOnly() {
        Map<String, Object> detail = OrderServiceImpl.buildRulePriceDetail(
                new BigDecimal("0.5"), 1.0, 20.0, 0.0, new BigDecimal("20"), "v1");
        assertEquals(Order.PRICE_BASIS_RULE, detail.get("priceBasis"));
        assertEquals(0, new BigDecimal("0").compareTo((BigDecimal) detail.get("continuedWeight")));
        assertEquals(0, BigDecimal.ZERO.compareTo((BigDecimal) detail.get("continuedFeeAmount")));
        assertEquals(0, new BigDecimal("20").compareTo((BigDecimal) detail.get("amount")));
    }

    @Test
    @DisplayName("5kg 200km 内：首重 ¥20 + 续重 4kg×¥6 = ¥44，明细合计等于 amount")
    void testContinuedFee() {
        Map<String, Object> detail = OrderServiceImpl.buildRulePriceDetail(
                new BigDecimal("5.0"), 1.0, 20.0, 6.0, new BigDecimal("44"), "v1");
        assertEquals(0, new BigDecimal("4").compareTo((BigDecimal) detail.get("continuedWeight")));
        assertEquals(0, new BigDecimal("24").compareTo((BigDecimal) detail.get("continuedFeeAmount")));
        BigDecimal sum = ((BigDecimal) detail.get("firstFee")).add((BigDecimal) detail.get("continuedFeeAmount"));
        assertEquals(0, ((BigDecimal) detail.get("amount")).compareTo(sum), "首重 + 续重金额应等于总价");
    }

    @Test
    @DisplayName("零头重量不计费：5.9kg 续重仍按 4kg 计")
    void testFractionalWeightRoundsDown() {
        Map<String, Object> detail = OrderServiceImpl.buildRulePriceDetail(
                new BigDecimal("5.9"), 1.0, 20.0, 6.0, new BigDecimal("44"), "v1");
        assertEquals(0, new BigDecimal("4").compareTo((BigDecimal) detail.get("continuedWeight")));
    }
}
