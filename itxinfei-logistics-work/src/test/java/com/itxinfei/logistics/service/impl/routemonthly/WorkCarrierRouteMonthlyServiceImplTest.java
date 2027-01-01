package com.itxinfei.logistics.service.impl.routemonthly;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.entity.loadplan.WorkLoadPlan;
import com.itxinfei.logistics.entity.routemonthly.WorkCarrierRouteMonthly;
import com.itxinfei.logistics.entity.routemonthly.WorkCarrierRouteMonthlyBill;
import com.itxinfei.logistics.entity.routemonthly.WorkCarrierRouteMonthlyBillDetail;
import com.itxinfei.logistics.mapper.loadplan.WorkLoadPlanMapper;
import com.itxinfei.logistics.mapper.routemonthly.WorkCarrierRouteMonthlyBillDetailMapper;
import com.itxinfei.logistics.mapper.routemonthly.WorkCarrierRouteMonthlyBillMapper;
import com.itxinfei.logistics.mapper.routemonthly.WorkCarrierRouteMonthlyMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * FTL-02 承运商固定路线包月单测（纯 Mockito，不启容器、不连库）。
 *
 * <p>覆盖的不变量：①协议表单校验（含趟次必须给超趟单价、周期与出账日边界）；
 * ②同承运商同线路生效协议周期不得重叠；③计费区间＝计费月 ∩ 协议周期，无交集不开单；
 * ④趟次只计已封签/已卸车且未被其他单结算的配载方案；⑤超趟数＝max(0, 趟次−含趟次)，
 * 不限趟不产生超趟费；⑥同协议同月唯一、已结算不可作废、作废释放明细趟次。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
class WorkCarrierRouteMonthlyServiceImplTest {

    private static final Long MONTHLY_ID = 14580000000001L;
    private static final Long OPERATOR = 1000L;

    private WorkCarrierRouteMonthlyMapper monthlyMapper;
    private WorkCarrierRouteMonthlyBillMapper billMapper;
    private WorkCarrierRouteMonthlyBillDetailMapper detailMapper;
    private WorkLoadPlanMapper planMapper;
    private WorkCarrierRouteMonthlyServiceImpl service;

    @BeforeAll
    static void initTableMeta() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, WorkCarrierRouteMonthly.class);
        TableInfoHelper.initTableInfo(assistant, WorkCarrierRouteMonthlyBill.class);
        TableInfoHelper.initTableInfo(assistant, WorkCarrierRouteMonthlyBillDetail.class);
        TableInfoHelper.initTableInfo(assistant, WorkLoadPlan.class);
    }

    @BeforeEach
    void setUp() {
        monthlyMapper = mock(WorkCarrierRouteMonthlyMapper.class);
        billMapper = mock(WorkCarrierRouteMonthlyBillMapper.class);
        detailMapper = mock(WorkCarrierRouteMonthlyBillDetailMapper.class);
        planMapper = mock(WorkLoadPlanMapper.class);
        service = new WorkCarrierRouteMonthlyServiceImpl(monthlyMapper, billMapper, detailMapper, planMapper);
    }

    // ==================== 协议校验 ====================

    @Test
    @DisplayName("含趟次但没填超趟单价 → 拒绝保存")
    void validateRejectsIncludedTripsWithoutExcessPrice() {
        WorkCarrierRouteMonthly form = monthly(3, null);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> WorkCarrierRouteMonthlyServiceImpl.validateMonthly(form));
        assertTrue(e.getMessage().contains("超趟单价"));
    }

    @Test
    @DisplayName("含趟次必须大于 0；不限趟应留空")
    void validateRejectsZeroIncludedTrips() {
        WorkCarrierRouteMonthly form = monthly(0, "300");
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> WorkCarrierRouteMonthlyServiceImpl.validateMonthly(form));
        assertTrue(e.getMessage().contains("含趟次"));
    }

    @Test
    @DisplayName("截止日早于起始日、出账日超出 1-28 → 均拒绝")
    void validateRejectsBadPeriodAndSettleDay() {
        WorkCarrierRouteMonthly bad = monthly(3, "300");
        bad.setPeriodEnd(bad.getPeriodStart().minusDays(1));
        assertThrows(IllegalArgumentException.class,
                () -> WorkCarrierRouteMonthlyServiceImpl.validateMonthly(bad));

        WorkCarrierRouteMonthly badDay = monthly(3, "300");
        badDay.setSettleDay(29);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> WorkCarrierRouteMonthlyServiceImpl.validateMonthly(badDay));
        assertTrue(e.getMessage().contains("出账日"));
    }

    @Test
    @DisplayName("合法表单通过校验")
    void validateAcceptsGoodForm() {
        WorkCarrierRouteMonthlyServiceImpl.validateMonthly(monthly(3, "300"));
    }

    @Test
    @DisplayName("同承运商同线路周期重叠 → 拒绝新建")
    void saveRejectsOverlappingPeriod() {
        WorkCarrierRouteMonthly form = monthly(3, "300");
        // 新建场景：夹具默认带 id，必须清空才会走 insert 分支
        form.setId(null);
        WorkCarrierRouteMonthly exist = monthly(2, "200");
        exist.setId(9L);
        when(monthlyMapper.selectList(any())).thenReturn(new ArrayList<>(List.of(exist)));

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.saveMonthly(form, OPERATOR));
        assertTrue(e.getMessage().contains("周期重叠"), "实际提示：" + e.getMessage());
        verify(monthlyMapper, never()).insert(ArgumentMatchers.<WorkCarrierRouteMonthly>any());
    }

    @Test
    @DisplayName("已终止协议不允许修改")
    void saveRejectsTerminatedMonthly() {
        WorkCarrierRouteMonthly form = monthly(3, "300");
        form.setId(MONTHLY_ID);
        WorkCarrierRouteMonthly exist = monthly(3, "300");
        exist.setId(MONTHLY_ID);
        exist.setStatus(WorkCarrierRouteMonthly.STATUS_TERMINATED);
        when(monthlyMapper.selectById(MONTHLY_ID)).thenReturn(exist);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.saveMonthly(form, OPERATOR));
        assertTrue(e.getMessage().contains("已终止"));
    }

    // ==================== 试算 ====================

    @Test
    @DisplayName("含 2 趟、实际 3 趟 → 超 1 趟，合计=月费+1×单价")
    void previewComputesExcess() {
        WorkCarrierRouteMonthly monthly = monthly(2, "300");
        monthly.setMonthlyAmount(new BigDecimal("5000"));
        when(monthlyMapper.selectById(MONTHLY_ID)).thenReturn(monthly);
        when(planMapper.selectList(any())).thenReturn(List.of(
                plan(1L, "LP001", at(3)), plan(2L, "LP002", at(4)), plan(3L, "LP003", at(5))));
        when(detailMapper.selectList(any())).thenReturn(new ArrayList<>());

        Map<String, Object> vo = service.previewBill(MONTHLY_ID, "2027-01");

        assertEquals(3, vo.get("tripCount"));
        assertEquals(1, vo.get("excessTrips"));
        assertEquals("300.00", vo.get("excessAmount"));
        assertEquals("5300.00", vo.get("totalAmount"));
        assertEquals(0, vo.get("settledExcludedCount"));
        assertEquals(LocalDate.of(2027, 1, 1), vo.get("billingStart"));
        assertEquals(LocalDate.of(2027, 1, 31), vo.get("billingEnd"));
        List<?> rows = (List<?>) vo.get("trips");
        assertEquals(3, rows.size());
        assertEquals(0, ((Map<?, ?>) rows.get(0)).get("excessFlag"));
        assertEquals("0.00", ((Map<?, ?>) rows.get(0)).get("amount"));
        assertEquals(1, ((Map<?, ?>) rows.get(2)).get("excessFlag"));
        assertEquals("300.00", ((Map<?, ?>) rows.get(2)).get("amount"));
    }

    @Test
    @DisplayName("不限趟 → 只有月费，不产生超趟费")
    void previewUnlimitedTripsHasNoExcess() {
        WorkCarrierRouteMonthly monthly = monthly(null, null);
        monthly.setMonthlyAmount(new BigDecimal("8000"));
        when(monthlyMapper.selectById(MONTHLY_ID)).thenReturn(monthly);
        List<WorkLoadPlan> plans = new ArrayList<>();
        for (long i = 1; i <= 5; i++) {
            plans.add(plan(i, "LP00" + i, at((int) i)));
        }
        when(planMapper.selectList(any())).thenReturn(plans);
        when(detailMapper.selectList(any())).thenReturn(new ArrayList<>());

        Map<String, Object> vo = service.previewBill(MONTHLY_ID, "2027-01");

        assertEquals(5, vo.get("tripCount"));
        assertEquals(0, vo.get("excessTrips"));
        assertEquals("8000.00", vo.get("totalAmount"));
        assertEquals("0.00", vo.get("excessAmount"));
    }

    @Test
    @DisplayName("已被其它核销单结算的趟次排除，并提示被排数量")
    void previewExcludesSettledTrips() {
        WorkCarrierRouteMonthly monthly = monthly(5, "300");
        when(monthlyMapper.selectById(MONTHLY_ID)).thenReturn(monthly);
        when(planMapper.selectList(any())).thenReturn(List.of(
                plan(1L, "LP001", at(3)), plan(2L, "LP002", at(4)), plan(3L, "LP003", at(5))));
        WorkCarrierRouteMonthlyBillDetail used = new WorkCarrierRouteMonthlyBillDetail();
        used.setLoadPlanId(2L);
        when(detailMapper.selectList(any())).thenReturn(new ArrayList<>(List.of(used)));

        Map<String, Object> vo = service.previewBill(MONTHLY_ID, "2027-01");

        assertEquals(2, vo.get("tripCount"));
        assertEquals(1, vo.get("settledExcludedCount"));
        assertEquals(0, vo.get("excessTrips"));
    }

    @Test
    @DisplayName("计费月不在协议周期内 → 不开单并说明")
    void previewRejectsMonthOutsidePeriod() {
        WorkCarrierRouteMonthly monthly = monthly(3, "300");
        monthly.setPeriodStart(LocalDate.of(2027, 3, 1));
        monthly.setPeriodEnd(LocalDate.of(2027, 12, 31));
        when(monthlyMapper.selectById(MONTHLY_ID)).thenReturn(monthly);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.previewBill(MONTHLY_ID, "2027-01"));
        assertTrue(e.getMessage().contains("不在协议的包月周期"));
    }

    @Test
    @DisplayName("计费月格式非法 → 提示 yyyy-MM")
    void previewRejectsBadMonthFormat() {
        WorkCarrierRouteMonthly monthly = monthly(3, "300");
        when(monthlyMapper.selectById(MONTHLY_ID)).thenReturn(monthly);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.previewBill(MONTHLY_ID, "2027/01"));
        assertTrue(e.getMessage().contains("yyyy-MM"));
    }

    // ==================== 出账 ====================

    @Test
    @DisplayName("同协议同月已出过单 → 拒绝出账")
    void generateRejectsDuplicateMonth() {
        WorkCarrierRouteMonthly monthly = monthly(2, "300");
        when(monthlyMapper.selectById(MONTHLY_ID)).thenReturn(monthly);
        WorkCarrierRouteMonthlyBill exist = new WorkCarrierRouteMonthlyBill();
        exist.setBillNo("RTM202701001");
        exist.setStatus(WorkCarrierRouteMonthlyBill.STATUS_CONFIRMED);
        when(billMapper.selectOne(any())).thenReturn(exist);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.generateBill(MONTHLY_ID, "2027-01", OPERATOR));
        assertTrue(e.getMessage().contains("已出核销单"));
        verify(billMapper, never()).insert(ArgumentMatchers.<WorkCarrierRouteMonthlyBill>any());
    }

    @Test
    @DisplayName("已终止协议不允许出账")
    void generateRejectsTerminatedMonthly() {
        WorkCarrierRouteMonthly monthly = monthly(2, "300");
        monthly.setStatus(WorkCarrierRouteMonthly.STATUS_TERMINATED);
        when(monthlyMapper.selectById(MONTHLY_ID)).thenReturn(monthly);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.generateBill(MONTHLY_ID, "2027-01", OPERATOR));
        assertTrue(e.getMessage().contains("已终止"));
        verify(billMapper, never()).insert(ArgumentMatchers.<WorkCarrierRouteMonthlyBill>any());
    }

    @Test
    @DisplayName("出账：单号 RTM+yyyyMM+序号，金额快照与逐趟明细落库")
    void generateWritesBillAndDetails() {
        WorkCarrierRouteMonthly monthly = monthly(2, "300");
        monthly.setMonthlyAmount(new BigDecimal("5000"));
        when(monthlyMapper.selectById(MONTHLY_ID)).thenReturn(monthly);
        when(billMapper.selectOne(any())).thenReturn(null);
        when(planMapper.selectList(any())).thenReturn(List.of(
                plan(11L, "LP011", at(3)), plan(12L, "LP012", at(4)), plan(13L, "LP013", at(5))));
        when(detailMapper.selectList(any())).thenReturn(new ArrayList<>());
        when(billMapper.insert(ArgumentMatchers.<WorkCarrierRouteMonthlyBill>any())).thenAnswer(inv -> {
            WorkCarrierRouteMonthlyBill b = inv.getArgument(0);
            b.setId(999L);
            return 1;
        });
        when(detailMapper.insert(ArgumentMatchers.<WorkCarrierRouteMonthlyBillDetail>any())).thenReturn(1);

        service.generateBill(MONTHLY_ID, "2027-01", OPERATOR);

        ArgumentCaptor<WorkCarrierRouteMonthlyBill> billCap =
                ArgumentCaptor.forClass(WorkCarrierRouteMonthlyBill.class);
        verify(billMapper).insert(billCap.capture());
        WorkCarrierRouteMonthlyBill saved = billCap.getValue();
        assertTrue(saved.getBillNo().startsWith("RTM202701"), "单号应为 RTM+yyyyMM+序号: " + saved.getBillNo());
        assertEquals("2027-01", saved.getBillingMonth());
        assertEquals(3, saved.getTripCount());
        assertEquals(1, saved.getExcessTrips());
        assertEquals("300.00", saved.getExcessAmount().toPlainString());
        assertEquals("5300.00", saved.getTotalAmount().toPlainString());
        assertEquals(WorkCarrierRouteMonthlyBill.STATUS_PENDING, saved.getStatus());

        ArgumentCaptor<WorkCarrierRouteMonthlyBillDetail> detailCap =
                ArgumentCaptor.forClass(WorkCarrierRouteMonthlyBillDetail.class);
        verify(detailMapper, times(3)).insert(detailCap.capture());
        List<WorkCarrierRouteMonthlyBillDetail> details = detailCap.getAllValues();
        assertEquals(1, details.get(0).getTripSeq());
        assertEquals(WorkCarrierRouteMonthlyBillDetail.NOT_EXCESS, details.get(0).getExcessFlag());
        assertEquals(3, details.get(2).getTripSeq());
        assertEquals(WorkCarrierRouteMonthlyBillDetail.EXCESS, details.get(2).getExcessFlag());
        assertEquals("300.00", details.get(2).getAmount().toPlainString());
        assertEquals(999L, details.get(2).getBillId());
    }

    // ==================== 状态流转 ====================

    @Test
    @DisplayName("确认：状态不匹配（更新 0 行）→ 拒绝")
    void confirmRejectsWrongStatus() {
        when(billMapper.update(any(), any())).thenReturn(0);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.confirmBill(1L, OPERATOR));
        assertTrue(e.getMessage().contains("待确认"));
    }

    @Test
    @DisplayName("结算：状态不匹配 → 拒绝")
    void settleRejectsWrongStatus() {
        when(billMapper.update(any(), any())).thenReturn(0);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.settleBill(1L, OPERATOR));
        assertTrue(e.getMessage().contains("已确认"));
    }

    @Test
    @DisplayName("作废：已结算不可作废")
    void voidRejectsSettledBill() {
        WorkCarrierRouteMonthlyBill bill = new WorkCarrierRouteMonthlyBill();
        bill.setId(1L);
        bill.setStatus(WorkCarrierRouteMonthlyBill.STATUS_SETTLED);
        when(billMapper.selectById(1L)).thenReturn(bill);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.voidBill(1L, "算错了", OPERATOR));
        assertTrue(e.getMessage().contains("已结算"));
        verify(detailMapper, never()).delete(any());
    }

    @Test
    @DisplayName("作废：成功后物理删明细，把趟次释放回去")
    void voidReleasesTrips() {
        WorkCarrierRouteMonthlyBill bill = new WorkCarrierRouteMonthlyBill();
        bill.setId(1L);
        bill.setBillNo("RTM202701001");
        bill.setStatus(WorkCarrierRouteMonthlyBill.STATUS_CONFIRMED);
        when(billMapper.selectById(1L)).thenReturn(bill);
        when(billMapper.update(any(), any())).thenReturn(1);

        assertTrue(service.voidBill(1L, "重算", OPERATOR));
        verify(detailMapper).delete(any());
    }

    @Test
    @DisplayName("终止协议：原因必填")
    void terminateRequiresReason() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.terminateMonthly(MONTHLY_ID, "  ", OPERATOR));
        assertTrue(e.getMessage().contains("终止原因"));
    }

    // ==================== 夹具 ====================

    private WorkCarrierRouteMonthly monthly(Integer includedTrips, String excessUnitPrice) {
        WorkCarrierRouteMonthly m = new WorkCarrierRouteMonthly();
        m.setId(MONTHLY_ID);
        m.setCarrierId(3001L);
        m.setCarrierName("武汉捷运物流");
        m.setTransportLineId(307L);
        m.setTransportLineName("武汉江岸-武昌");
        m.setTripsId(407L);
        m.setTripsName("江岸-武昌 08:00 班次");
        m.setPeriodStart(LocalDate.of(2027, 1, 1));
        m.setPeriodEnd(LocalDate.of(2027, 12, 31));
        m.setMonthlyAmount(new BigDecimal("5000"));
        m.setIncludedTrips(includedTrips);
        m.setExcessUnitPrice(excessUnitPrice == null ? null : new BigDecimal(excessUnitPrice));
        m.setSettleDay(5);
        m.setStatus(WorkCarrierRouteMonthly.STATUS_ACTIVE);
        return m;
    }

    private WorkLoadPlan plan(long id, String planNo, LocalDateTime departAt) {
        WorkLoadPlan p = new WorkLoadPlan();
        p.setId(id);
        p.setPlanNo(planNo);
        p.setTruckId(501L);
        p.setPlanDepartureTime(departAt);
        p.setStatus(WorkLoadPlan.STATUS_SEALED);
        return p;
    }

    private LocalDateTime at(int day) {
        return LocalDateTime.of(2027, 1, day, 8, 0);
    }
}
