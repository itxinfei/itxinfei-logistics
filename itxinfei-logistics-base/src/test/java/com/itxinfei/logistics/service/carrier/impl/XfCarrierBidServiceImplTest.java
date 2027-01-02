package com.itxinfei.logistics.service.carrier.impl;

import com.itxinfei.logistics.entity.carrier.XfCarrier;
import com.itxinfei.logistics.entity.carrier.XfCarrierBid;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 承运商线路竞价口径单测（CAP-01 ④ 改完版）。
 *
 * <p>不依赖 Spring / 数据库：只测校验、计价单位、有效期、区间重叠、严格准入与排序这些纯口径方法。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@DisplayName("线路竞价：校验 / 计价单位 / 有效期 / 严格准入 / 排序")
class XfCarrierBidServiceImplTest {

    private static final LocalDate TODAY = LocalDate.of(2027, 1, 1);

    private XfCarrierBid validBid() {
        XfCarrierBid bid = new XfCarrierBid();
        bid.setLineId(1L);
        bid.setCarrierId(2L);
        bid.setPriceUnit(XfCarrierBid.PRICE_UNIT_TRIP);
        bid.setPrice(new BigDecimal("1200.00"));
        bid.setEstimatedHours(new BigDecimal("12"));
        bid.setValidFrom(LocalDate.of(2027, 1, 1));
        bid.setValidTo(LocalDate.of(2027, 6, 30));
        return bid;
    }

    /** 默认造一个严格准入合格的承运商：合作中 + 许可证号 + 未过期 */
    private XfCarrier carrier(int status, LocalDate licenseExpiry) {
        XfCarrier c = new XfCarrier();
        c.setName("测试承运商");
        c.setStatus(status);
        c.setLicenseNo("浙交运管许可字330100000001号");
        c.setLicenseExpiry(licenseExpiry);
        return c;
    }

    private Map<String, Object> row(String price, String hours, String onTimeRate) {
        Map<String, Object> m = new HashMap<>();
        m.put("carrierName", "C" + price + "/" + hours + "/" + onTimeRate);
        m.put("price", new BigDecimal(price));
        m.put("estimatedHours", new BigDecimal(hours));
        m.put("onTimeRate", onTimeRate == null ? null : new BigDecimal(onTimeRate));
        return m;
    }

    @Test
    @DisplayName("校验：线路/承运商/报价/时效/日期必填与范围")
    void validateRejectsBadInput() {
        assertThrows(IllegalArgumentException.class, () -> XfCarrierBidServiceImpl.validateBid(null));

        XfCarrierBid noLine = validBid();
        noLine.setLineId(null);
        assertThrows(IllegalArgumentException.class, () -> XfCarrierBidServiceImpl.validateBid(noLine));

        XfCarrierBid noCarrier = validBid();
        noCarrier.setCarrierId(null);
        assertThrows(IllegalArgumentException.class, () -> XfCarrierBidServiceImpl.validateBid(noCarrier));

        XfCarrierBid zeroPrice = validBid();
        zeroPrice.setPrice(BigDecimal.ZERO);
        assertThrows(IllegalArgumentException.class, () -> XfCarrierBidServiceImpl.validateBid(zeroPrice));

        XfCarrierBid zeroHours = validBid();
        zeroHours.setEstimatedHours(BigDecimal.ZERO);
        assertThrows(IllegalArgumentException.class, () -> XfCarrierBidServiceImpl.validateBid(zeroHours));

        XfCarrierBid tooLong = validBid();
        tooLong.setEstimatedHours(new BigDecimal("721"));
        assertThrows(IllegalArgumentException.class, () -> XfCarrierBidServiceImpl.validateBid(tooLong));

        XfCarrierBid reversed = validBid();
        reversed.setValidFrom(LocalDate.of(2027, 6, 1));
        reversed.setValidTo(LocalDate.of(2027, 5, 31));
        assertThrows(IllegalArgumentException.class, () -> XfCarrierBidServiceImpl.validateBid(reversed));

        // 计价单位：空=默认 1 允许；1/2/3 允许；其它拒绝
        XfCarrierBid noUnit = validBid();
        noUnit.setPriceUnit(null);
        assertDoesNotThrow(() -> XfCarrierBidServiceImpl.validateBid(noUnit));
        XfCarrierBid badUnit = validBid();
        badUnit.setPriceUnit(4);
        assertThrows(IllegalArgumentException.class, () -> XfCarrierBidServiceImpl.validateBid(badUnit));

        assertDoesNotThrow(() -> XfCarrierBidServiceImpl.validateBid(validBid()));
    }

    @Test
    @DisplayName("计价单位：1/2/3 合法，名称与非法值")
    void priceUnitRule() {
        assertTrue(XfCarrierBidServiceImpl.isValidPriceUnit(XfCarrierBid.PRICE_UNIT_TRIP));
        assertTrue(XfCarrierBidServiceImpl.isValidPriceUnit(XfCarrierBid.PRICE_UNIT_TON));
        assertTrue(XfCarrierBidServiceImpl.isValidPriceUnit(XfCarrierBid.PRICE_UNIT_VOLUME));
        assertFalse(XfCarrierBidServiceImpl.isValidPriceUnit(0));
        assertFalse(XfCarrierBidServiceImpl.isValidPriceUnit(4));
        assertFalse(XfCarrierBidServiceImpl.isValidPriceUnit(null));

        assertEquals("元/趟", XfCarrierBid.priceUnitName(1));
        assertEquals("元/吨", XfCarrierBid.priceUnitName(2));
        assertEquals("元/方", XfCarrierBid.priceUnitName(3));
        assertEquals("", XfCarrierBid.priceUnitName(4));
        assertEquals("", XfCarrierBid.priceUnitName(null));
    }

    @Test
    @DisplayName("有效期：空端点不限，起止日含当日")
    void effectiveRangeInclusive() {
        assertTrue(XfCarrierBidServiceImpl.isEffectiveOn(null, null, TODAY));
        assertTrue(XfCarrierBidServiceImpl.isEffectiveOn(TODAY, TODAY, TODAY));
        assertFalse(XfCarrierBidServiceImpl.isEffectiveOn(TODAY.plusDays(1), null, TODAY));
        assertFalse(XfCarrierBidServiceImpl.isEffectiveOn(null, TODAY.minusDays(1), TODAY));
    }

    @Test
    @DisplayName("区间重叠：空端点不限，边界相接算重叠")
    void overlapRule() {
        LocalDate a1 = LocalDate.of(2027, 1, 1);
        LocalDate a2 = LocalDate.of(2027, 3, 31);
        LocalDate b1 = LocalDate.of(2027, 4, 1);
        LocalDate b2 = LocalDate.of(2027, 6, 30);
        // 前后不相交
        assertFalse(XfCarrierBidServiceImpl.rangesOverlap(a1, a2, b1, b2));
        // 首尾相接（含当日）算重叠
        assertTrue(XfCarrierBidServiceImpl.rangesOverlap(a1, LocalDate.of(2027, 4, 1), b1, b2));
        // 包含关系
        assertTrue(XfCarrierBidServiceImpl.rangesOverlap(a1, b2, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 28)));
        // 空端点视为不限
        assertTrue(XfCarrierBidServiceImpl.rangesOverlap(null, null, b1, b2));
        assertTrue(XfCarrierBidServiceImpl.rangesOverlap(a1, null, b1, b2));
    }

    @Test
    @DisplayName("严格准入：合作中 + 许可证已登记 + 有效期未过期（空证拦截，到期当天即过期）")
    void strictEligibilityRule() {
        // 合格
        assertNull(XfCarrierBidServiceImpl.eligibilityError(
                carrier(XfCarrier.STATUS_ACTIVE, TODAY.plusDays(1)), TODAY));
        assertTrue(XfCarrierBidServiceImpl.eligibleForCompare(
                carrier(XfCarrier.STATUS_ACTIVE, TODAY.plusDays(1)), TODAY));

        // 到期当天 / 已过期 → 拦截
        assertEquals("承运商道路运输许可证已过期（有效期至 2027-01-01），不能参与竞价：测试承运商",
                XfCarrierBidServiceImpl.eligibilityError(carrier(XfCarrier.STATUS_ACTIVE, TODAY), TODAY));
        assertTrue(XfCarrierBidServiceImpl.eligibilityError(
                carrier(XfCarrier.STATUS_ACTIVE, TODAY.minusDays(1)), TODAY).contains("已过期"));

        // 许可证号为空 / 有效期为空 → 拦截（与调度池宽口径不同）
        XfCarrier noLicenseNo = carrier(XfCarrier.STATUS_ACTIVE, TODAY.plusDays(30));
        noLicenseNo.setLicenseNo("  ");
        assertTrue(XfCarrierBidServiceImpl.eligibilityError(noLicenseNo, TODAY).contains("未登记道路运输许可证"));

        XfCarrier noExpiry = carrier(XfCarrier.STATUS_ACTIVE, null);
        assertTrue(XfCarrierBidServiceImpl.eligibilityError(noExpiry, TODAY).contains("未登记道路运输许可证有效期"));

        // 暂停 / 黑名单 → 拦截
        assertTrue(XfCarrierBidServiceImpl.eligibilityError(
                carrier(XfCarrier.STATUS_SUSPENDED, TODAY.plusDays(30)), TODAY).contains("暂停合作"));
        assertTrue(XfCarrierBidServiceImpl.eligibilityError(
                carrier(XfCarrier.STATUS_BLACKLIST, TODAY.plusDays(30)), TODAY).contains("黑名单"));

        // 承运商不存在
        assertEquals("承运商不存在", XfCarrierBidServiceImpl.eligibilityError(null, TODAY));
        assertFalse(XfCarrierBidServiceImpl.eligibleForCompare(null, TODAY));
    }

    @Test
    @DisplayName("排序：报价升序 → 时效升序 → 准时率降序，无准时率排最后")
    void rankComparatorOrder() {
        List<Map<String, Object>> rows = new ArrayList<>(List.of(
                row("1500", "8", "90"),
                row("1200", "12", "80"),
                row("1200", "10", "70"),
                row("1200", "10", "95"),
                row("1200", "10", null)
        ));
        rows.sort(XfCarrierBidServiceImpl.RANK_COMPARATOR);
        assertEquals("C1200/10/95", rows.get(0).get("carrierName"));
        assertEquals("C1200/10/70", rows.get(1).get("carrierName"));
        assertEquals("C1200/10/null", rows.get(2).get("carrierName"));
        assertEquals("C1200/12/80", rows.get(3).get("carrierName"));
        assertEquals("C1500/8/90", rows.get(4).get("carrierName"));
    }
}
