package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.entity.FreightBill;
import com.itxinfei.logistics.mapper.FreightBillMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.mockito.MockitoAnnotations;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;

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
 * 月结锁定 / 反锁单测（《139》D-71② A 钱路闭环，m1=独立标志位、m3=freeze_all）。
 *
 * <p>只覆盖闸口本身：锁定前置校验、CAS 结果、反锁原因必填与留痕、以及锁定后各写动作被拒。
 * 不依赖 Spring 容器与数据库——MyBatis-Plus 的 CAS 更新链抽为 protected  seam（{@code lockByCas}/{@code unlockByCas}），
 * 与其它需要避开 MP 链式查询的用例同一手法（覆写数据出入口）。</p>
 */
@DisplayName("运费账单月结锁定与反锁")
class FreightBillLockServiceImplTest {

    private AutoCloseable mocks;
    private FreightBillMapper baseMapper;
    private FreightBillServiceImpl service;

    @BeforeEach
    void setUp() {
        mocks = MockitoAnnotations.openMocks(this);
        baseMapper = mock(FreightBillMapper.class);
        service = spy(new FreightBillServiceImpl());
        ReflectionTestUtils.setField(service, "baseMapper", baseMapper);
        // CAS 落库替身：默认成功；需要模拟并发未命中时单独改 false
        doReturn(true).when(service).lockByCas(any(), any(), any());
        doReturn(true).when(service).unlockByCas(any(), any(), any(), any());
    }

    @org.junit.jupiter.api.AfterEach
    void tearDown() throws Exception {
        mocks.close();
    }

    private FreightBill bill(int status, int lockStatus) {
        FreightBill b = new FreightBill();
        b.setId(1001L);
        b.setBillNo("FB1001");
        b.setCustomerId("C001");
        b.setStatus(status);
        b.setLockStatus(lockStatus);
        b.setTotalAmount(BigDecimal.TEN);
        return b;
    }

    // ---------------- 锁定 ----------------

    @Test
    @DisplayName("锁定：账单不存在返回 404")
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
                .thenReturn(bill(FreightBill.STATUS_PENDING, FreightBill.LOCK_STATUS_UNLOCKED));
        XfException e = assertThrows(XfException.class, () -> service.lock(1001L, 9L));
        assertEquals(400, e.getCode());
        assertEquals("仅已确认账单可锁定", e.getMsg());
    }

    @Test
    @DisplayName("锁定：CAS 未命中（并发或已锁定）返回 409")
    void lock_casMiss_throws409() {
        when(baseMapper.selectById(1001L))
                .thenReturn(bill(FreightBill.STATUS_CONFIRMED, FreightBill.LOCK_STATUS_UNLOCKED));
        doReturn(false).when(service).lockByCas(any(), any(), any());
        XfException e = assertThrows(XfException.class, () -> service.lock(1001L, 9L));
        assertEquals(409, e.getCode());
        assertEquals("账单状态已变更，请刷新重试", e.getMsg());
    }

    @Test
    @DisplayName("锁定：已确认未锁定时成功并落 CAS")
    void lock_confirmedBill_ok() {
        when(baseMapper.selectById(1001L))
                .thenReturn(bill(FreightBill.STATUS_CONFIRMED, FreightBill.LOCK_STATUS_UNLOCKED));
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
                .thenReturn(bill(FreightBill.STATUS_CONFIRMED, FreightBill.LOCK_STATUS_UNLOCKED));
        XfException e = assertThrows(XfException.class, () -> service.unlock(1001L, "口径需重核", 9L));
        assertEquals(400, e.getCode());
        assertEquals("账单未锁定，无需反锁", e.getMsg());
    }

    @Test
    @DisplayName("反锁：已锁定且原因非空成功并落 CAS（原因随更新留痕）")
    void unlock_lockedBill_ok() {
        when(baseMapper.selectById(1001L))
                .thenReturn(bill(FreightBill.STATUS_CONFIRMED, FreightBill.LOCK_STATUS_LOCKED));
        service.unlock(1001L, "口径需重核", 9L);
        verify(service).unlockByCas(eq(1001L), eq("口径需重核"), eq(9L), any());
    }

    // ---------------- 全冻（m3=freeze_all）----------------

    @Test
    @DisplayName("全冻：已锁定账单核销被拒且不落写")
    void frozen_writeOff_rejected() {
        when(baseMapper.selectById(1001L))
                .thenReturn(bill(FreightBill.STATUS_CONFIRMED, FreightBill.LOCK_STATUS_LOCKED));
        XfException e = assertThrows(XfException.class, () -> service.writeOff(1001L, 9L));
        assertEquals("账单已锁定，请先反锁", e.getMsg());
        verify(baseMapper, never()).updateById(any(FreightBill.class));
    }

    @Test
    @DisplayName("全冻：已锁定账单确认被拒且不落写")
    void frozen_confirm_rejected() {
        // confirm 的状态闸在前（仅待确认可确认），所以要走到锁闸必须构造「待确认 + 已锁定」的越权数据
        when(baseMapper.selectById(1001L))
                .thenReturn(bill(FreightBill.STATUS_PENDING, FreightBill.LOCK_STATUS_LOCKED));
        XfException e = assertThrows(XfException.class, () -> service.confirm(1001L, 9L));
        assertEquals("账单已锁定，请先反锁", e.getMsg());
        verify(baseMapper, never()).updateById(any(FreightBill.class));
    }

    @Test
    @DisplayName("全冻：已锁定账单作废被拒且不落写")
    void frozen_void_rejected() {
        when(baseMapper.selectById(1001L))
                .thenReturn(bill(FreightBill.STATUS_CONFIRMED, FreightBill.LOCK_STATUS_LOCKED));
        XfException e = assertThrows(XfException.class, () -> service.voidBill(1001L, 9L, "重复出账"));
        assertEquals("账单已锁定，请先反锁", e.getMsg());
        verify(baseMapper, never()).updateById(any(FreightBill.class));
    }

    @Test
    @DisplayName("全冻：已锁定账单转争议 / 标记差异原因被拒且不落写")
    void frozen_disputeAndDiffReason_rejected() {
        when(baseMapper.selectById(1001L))
                .thenReturn(bill(FreightBill.STATUS_CONFIRMED, FreightBill.LOCK_STATUS_LOCKED));
        assertEquals("账单已锁定，请先反锁",
                assertThrows(XfException.class, () -> service.dispute(1001L, 9L, "单价有异议")).getMsg());
        assertEquals("账单已锁定，请先反锁",
                assertThrows(XfException.class,
                        () -> service.markDiffReason(1001L, "PRICE_DIFF", "单价口径", 9L)).getMsg());
        verify(baseMapper, never()).updateById(any(FreightBill.class));
    }

    @Test
    @DisplayName("生成闸口：同客户同账期已有锁定账单时拒绝重新出账")
    void generate_samePeriodLocked_rejected() {
        when(baseMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(1L);
        XfException e = assertThrows(XfException.class,
                () -> service.generate("C001", LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31), 9L));
        assertEquals(400, e.getCode());
        assertEquals("该客户该账期账单已锁定（已关账），如需调整请先反锁", e.getMsg());
        verify(baseMapper, never()).insert(any(FreightBill.class));
    }
}
