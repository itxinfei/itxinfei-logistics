package com.itxinfei.logistics.service.impl;

import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.entity.CarrierPayableBill;
import com.itxinfei.logistics.mapper.CarrierPayableBillMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockitoAnnotations;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

/**
 * 付款申请月结闸口单测（《139》D-71② A 钱路闭环，m3=freeze_all）。
 *
 * <p>只覆盖 {@code PayablePaymentServiceImpl#apply} 的冻结校验：已关账对账单不得发起付款申请。
 * 其余流程（幂等、审批）不在本批范围。</p>
 */
@DisplayName("付款申请与月结锁定")
class PayablePaymentLockServiceImplTest {

    private AutoCloseable mocks;
    private CarrierPayableBillMapper billMapper;
    private PayablePaymentServiceImpl service;

    @BeforeEach
    void setUp() {
        mocks = MockitoAnnotations.openMocks(this);
        billMapper = mock(CarrierPayableBillMapper.class);
        service = spy(new PayablePaymentServiceImpl());
        ReflectionTestUtils.setField(service, "billMapper", billMapper);
    }

    @org.junit.jupiter.api.AfterEach
    void tearDown() throws Exception {
        mocks.close();
    }

    @Test
    @DisplayName("冻结：已锁定对账单申请付款被拒（400）")
    void apply_lockedBill_rejected() {
        CarrierPayableBill bill = new CarrierPayableBill();
        bill.setId(1001L);
        bill.setBillNo("PB1001");
        bill.setStatus(CarrierPayableBill.STATUS_CONFIRMED);
        bill.setLockStatus(CarrierPayableBill.LOCK_STATUS_LOCKED);
        bill.setTotalAmount(BigDecimal.TEN);
        when(billMapper.selectById(1001L)).thenReturn(bill);
        XfException e = assertThrows(XfException.class, () -> service.apply(1001L, 9L));
        assertEquals(400, e.getCode());
        assertEquals("对账单已锁定（已关账），请先反锁后再申请付款", e.getMsg());
    }

    @Test
    @DisplayName("边界：对账单不存在按参数非法处理")
    void apply_missingBill_illegalArgument() {
        when(billMapper.selectById(1001L)).thenReturn(null);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> service.apply(1001L, 9L));
        assertEquals("对账单不存在", e.getMessage());
    }
}
