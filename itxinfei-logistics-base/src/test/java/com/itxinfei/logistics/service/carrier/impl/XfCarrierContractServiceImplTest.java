package com.itxinfei.logistics.service.carrier.impl;

import com.itxinfei.logistics.entity.carrier.XfCarrierContract;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 承运商合同台账口径单测（CAP-01）。
 *
 * <p>不依赖 Spring / 数据库：只测校验与区间重叠这些纯口径方法。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@DisplayName("承运商合同台账：校验 / 有效期重叠")
class XfCarrierContractServiceImplTest {

    private XfCarrierContract validContract() {
        XfCarrierContract c = new XfCarrierContract();
        c.setCarrierId(2L);
        c.setContractNo("HT-2027-001");
        c.setContractName("2027 年度干线运输合同");
        c.setStartDate(LocalDate.of(2027, 1, 1));
        c.setEndDate(LocalDate.of(2027, 12, 31));
        c.setAmount(new BigDecimal("120000.00"));
        return c;
    }

    @Test
    @DisplayName("校验：合同编号/起止日/金额必填与范围")
    void validateRejectsBadInput() {
        assertThrows(IllegalArgumentException.class, () -> XfCarrierContractServiceImpl.validateContract(null));

        XfCarrierContract noCarrier = validContract();
        noCarrier.setCarrierId(null);
        assertThrows(IllegalArgumentException.class, () -> XfCarrierContractServiceImpl.validateContract(noCarrier));

        XfCarrierContract blankNo = validContract();
        blankNo.setContractNo("  ");
        assertThrows(IllegalArgumentException.class, () -> XfCarrierContractServiceImpl.validateContract(blankNo));

        XfCarrierContract tooLongNo = validContract();
        tooLongNo.setContractNo("A".repeat(XfCarrierContract.MAX_NO_LENGTH + 1));
        assertThrows(IllegalArgumentException.class, () -> XfCarrierContractServiceImpl.validateContract(tooLongNo));

        XfCarrierContract noStart = validContract();
        noStart.setStartDate(null);
        assertThrows(IllegalArgumentException.class, () -> XfCarrierContractServiceImpl.validateContract(noStart));

        XfCarrierContract noEnd = validContract();
        noEnd.setEndDate(null);
        assertThrows(IllegalArgumentException.class, () -> XfCarrierContractServiceImpl.validateContract(noEnd));

        XfCarrierContract reversed = validContract();
        reversed.setStartDate(LocalDate.of(2027, 6, 1));
        reversed.setEndDate(LocalDate.of(2027, 5, 31));
        assertThrows(IllegalArgumentException.class, () -> XfCarrierContractServiceImpl.validateContract(reversed));

        XfCarrierContract negativeAmount = validContract();
        negativeAmount.setAmount(new BigDecimal("-1"));
        assertThrows(IllegalArgumentException.class, () -> XfCarrierContractServiceImpl.validateContract(negativeAmount));

        // 编辑时允许不传 carrierId（沿用库内值）
        XfCarrierContract edit = validContract();
        edit.setId(9L);
        edit.setCarrierId(null);
        assertDoesNotThrow(() -> XfCarrierContractServiceImpl.validateContract(edit));

        assertDoesNotThrow(() -> XfCarrierContractServiceImpl.validateContract(validContract()));
    }

    @Test
    @DisplayName("有效期重叠：闭区间相交判重，相邻不重叠")
    void overlapRule() {
        LocalDate s1 = LocalDate.of(2027, 1, 1);
        LocalDate e1 = LocalDate.of(2027, 6, 30);
        LocalDate s2 = LocalDate.of(2027, 7, 1);
        LocalDate e2 = LocalDate.of(2027, 12, 31);

        // 首尾相接（6-30 与 7-1）不算重叠
        assertFalse(XfCarrierContractServiceImpl.rangesOverlap(s1, e1, s2, e2));
        assertTrue(XfCarrierContractServiceImpl.rangesOverlap(s1, e1, e1, e1));
        assertTrue(XfCarrierContractServiceImpl.rangesOverlap(s1, e1, LocalDate.of(2027, 3, 1), LocalDate.of(2027, 3, 31)));
        assertTrue(XfCarrierContractServiceImpl.rangesOverlap(s1, e1, s1, e2));
    }
}
