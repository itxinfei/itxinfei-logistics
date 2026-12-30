package com.itxinfei.logistics.service.impl;

import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.entity.CarrierPayableBill;
import com.itxinfei.logistics.entity.CarrierPayableBillDiff;
import com.itxinfei.logistics.mapper.CarrierPayableBillDiffMapper;
import com.itxinfei.logistics.mapper.CarrierPayableBillMapper;
import com.itxinfei.logistics.mapper.CarrierPayableMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockitoAnnotations;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 应付对账单月结锁定 / 反锁单测（《139》D-71② A 钱路闭环，m2=both、m3=freeze_all）。
 *
 * <p>与 {@link FreightBillLockServiceImplTest} 同一手法：CAS 更新抽为 protected seam
 * （{@code lockByCas}/{@code unlockByCas}）后由 spy 覆写，避开 MyBatis-Plus 链式 wrapper
 * 在无容器环境下的行为依赖。</p>
 */
@DisplayName("应付对账单月结锁定与反锁")
class CarrierPayableBillLockServiceImplTest {

    private AutoCloseable mocks;
    private CarrierPayableBillMapper baseMapper;
    private CarrierPayableMapper payableMapper;
    private CarrierPayableBillDiffMapper diffMapper;
    private CarrierPayableBillServiceImpl service;

    @BeforeEach
    void setUp() {
        mocks = MockitoAnnotations.openMocks(this);
        baseMapper = mock(CarrierPayableBillMapper.class);
        payableMapper = mock(CarrierPayableMapper.class);
        diffMapper = mock(CarrierPayableBillDiffMapper.class);
        service = spy(new CarrierPayableBillServiceImpl());
        ReflectionTestUtils.setField(service, "baseMapper", baseMapper);
        ReflectionTestUtils.setField(service, "payableMapper", payableMapper);
        ReflectionTestUtils.setField(service, "diffMapper", diffMapper);
        // CAS 落库替身：默认成功；需要模拟并发未命中时单独改 false
        doReturn(true).when(service).lockByCas(any(), any(), any());
        doReturn(true).when(service).unlockByCas(any(), any(), any(), any());
    }

    @org.junit.jupiter.api.AfterEach
    void tearDown() throws Exception {
        mocks.close();
    }

    private CarrierPayableBill bill(int status, int lockStatus) {
        CarrierPayableBill b = new CarrierPayableBill();
        b.setId(1001L);
        b.setBillNo("PB1001");
        b.setCarrierId(2001L);
        b.setPeriodMonth("2026-12");
        b.setStatus(status);
        b.setLockStatus(lockStatus);
        b.setTotalAmount(BigDecimal.TEN);
        return b;
    }

    // ---------------- 锁定 ----------------

    @Test
    @DisplayName("锁定：对账单不存在返回 404")
    void lock_missingBill_throws404() {
        when(baseMapper.selectById(1001L)).thenReturn(null);
        XfException e = assertThrows(XfException.class, () -> service.lock(1001L, 9L));
        assertEquals(404, e.getCode());
        verify(service, never()).lockByCas(any(), any(), any());
    }

    @Test
    @DisplayName("锁定：仅已确认可锁，待确认返回 400")
    void lock_pendingBill_throws400() {
        when(baseMapper.selectById(1001L))
                .thenReturn(bill(CarrierPayableBill.STATUS_PENDING, CarrierPayableBill.LOCK_STATUS_UNLOCKED));
        XfException e = assertThrows(XfException.class, () -> service.lock(1001L, 9L));
        assertEquals(400, e.getCode());
        assertEquals("仅已确认对账单可锁定", e.getMsg());
    }

    @Test
    @DisplayName("锁定：CAS 未命中（并发或已锁定）返回 409")
    void lock_casMiss_throws409() {
        when(baseMapper.selectById(1001L))
                .thenReturn(bill(CarrierPayableBill.STATUS_CONFIRMED, CarrierPayableBill.LOCK_STATUS_UNLOCKED));
        doReturn(false).when(service).lockByCas(any(), any(), any());
        XfException e = assertThrows(XfException.class, () -> service.lock(1001L, 9L));
        assertEquals(409, e.getCode());
        assertEquals("对账单状态已变更，请刷新重试", e.getMsg());
    }

    @Test
    @DisplayName("锁定：已确认未锁定时成功并落 CAS")
    void lock_confirmedBill_ok() {
        when(baseMapper.selectById(1001L))
                .thenReturn(bill(CarrierPayableBill.STATUS_CONFIRMED, CarrierPayableBill.LOCK_STATUS_UNLOCKED));
        service.lock(1001L, 9L);
        verify(service).lockByCas(eq(1001L), eq(9L), any());
    }

    // ---------------- 反锁 ----------------

    @Test
    @DisplayName("反锁：原因空白返回 400，且不查库")
    void unlock_blankReason_throws400() {
        XfException e = assertThrows(XfException.class, () -> service.unlock(1001L, "  ", 9L));
        assertEquals(400, e.getCode());
        assertEquals("反锁原因必填", e.getMsg());
        verify(baseMapper, never()).selectById(any());
    }

    @Test
    @DisplayName("反锁：未锁定返回 400")
    void unlock_notLocked_throws400() {
        when(baseMapper.selectById(1001L))
                .thenReturn(bill(CarrierPayableBill.STATUS_CONFIRMED, CarrierPayableBill.LOCK_STATUS_UNLOCKED));
        XfException e = assertThrows(XfException.class, () -> service.unlock(1001L, "口径需重核", 9L));
        assertEquals(400, e.getCode());
        assertEquals("对账单未锁定，无需反锁", e.getMsg());
    }

    @Test
    @DisplayName("反锁：已锁定且原因非空成功并落 CAS（原因随更新留痕）")
    void unlock_lockedBill_ok() {
        when(baseMapper.selectById(1001L))
                .thenReturn(bill(CarrierPayableBill.STATUS_CONFIRMED, CarrierPayableBill.LOCK_STATUS_LOCKED));
        service.unlock(1001L, "口径需重核", 9L);
        verify(service).unlockByCas(eq(1001L), eq("口径需重核"), eq(9L), any());
    }

    // ---------------- 全冻（m3=freeze_all）----------------

    @Test
    @DisplayName("全冻：已锁定对账单追加差异被拒且不落写")
    void frozen_addDiff_rejected() {
        when(baseMapper.selectById(1001L))
                .thenReturn(bill(CarrierPayableBill.STATUS_PENDING, CarrierPayableBill.LOCK_STATUS_LOCKED));
        XfException e = assertThrows(XfException.class,
                () -> service.addDiff(1001L, 3001L, new BigDecimal("-50.00"),
                        CarrierPayableBillDiff.REASON_PRICE_DIFF, "单价口径", 9L));
        assertEquals("对账单已锁定，请先反锁", e.getMsg());
        verify(diffMapper, never()).insert(any(CarrierPayableBillDiff.class));
    }

    @Test
    @DisplayName("全冻：已锁定对账单删除差异被拒且不落写")
    void frozen_removeDiff_rejected() {
        CarrierPayableBillDiff diff = new CarrierPayableBillDiff();
        diff.setId(5001L);
        diff.setBillId(1001L);
        when(diffMapper.selectById(5001L)).thenReturn(diff);
        when(baseMapper.selectById(1001L))
                .thenReturn(bill(CarrierPayableBill.STATUS_PENDING, CarrierPayableBill.LOCK_STATUS_LOCKED));
        XfException e = assertThrows(XfException.class, () -> service.removeDiff(5001L, 9L));
        assertEquals("对账单已锁定，请先反锁", e.getMsg());
        verify(diffMapper, never()).deleteById(any());
    }

    @Test
    @DisplayName("生成闸口：同承运商同账期已有锁定对账单时拒绝重新出账")
    void generate_sameCarrierPeriodLocked_rejected() {
        doReturn(1L).when(service).countLocked(eq(2001L), eq("2026-12"));
        XfException e = assertThrows(XfException.class,
                () -> service.generate(2001L, "2026-12", 9L));
        assertEquals(400, e.getCode());
        assertEquals("该承运商该账期对账单已锁定（已关账），如需调整请先反锁", e.getMsg());
        verify(baseMapper, never()).insert(any(CarrierPayableBill.class));
    }
}
