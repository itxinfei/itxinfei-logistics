/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/logistics
 * 描述：EMS 快递对账口径与状态机测试（EMS-04）
 */
package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.DTO.EmsReconcileImportDTO;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.entity.EmsIntakeRecord;
import com.itxinfei.logistics.entity.EmsReconcileBill;
import com.itxinfei.logistics.entity.EmsReconcileItem;
import com.itxinfei.logistics.mapper.EmsIntakeRecordMapper;
import com.itxinfei.logistics.mapper.EmsReconcileBillMapper;
import com.itxinfei.logistics.mapper.EmsReconcileItemMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * EMS-04 快递对账守住的规则：
 * <ol>
 *   <li>重量容差：绝对差 ≤ 0.5kg 或相对差 ≤ 10% 判一致，否则重量差异；缺重量不判差异。</li>
 *   <li>三类差异齐全：账单有系统无 → 仅账单；重量超差 → 重量差异；账期内有收件但账单没有 → 仅系统。</li>
 *   <li>同渠道同账期只允许一张有效账单，作废后可重导（作废单不参与判重）。</li>
 *   <li>确认前必须把差异处理或忽略完；已确认的账单不能再改差异。</li>
 *   <li>状态机：只有已对账可确认、只有已确认可结算、已结算不可作废。</li>
 * </ol>
 *
 * <p>纯 Mockito：三个 mapper 全 mock；LambdaQueryWrapper 构造需要实体表信息，{@link BeforeAll} 里先初始化。</p>
 */
@DisplayName("EMS 快递对账口径与状态机")
public class EmsReconcileServiceImplTest {

    private static final Long BILL_ID = 9000000000000001L;
    private static final Long OPERATOR = 1000L;

    private EmsReconcileBillMapper billMapper;
    private EmsReconcileItemMapper itemMapper;
    private EmsIntakeRecordMapper intakeMapper;
    private EmsReconcileServiceImpl service;

    @BeforeAll
    static void initTableMeta() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, EmsReconcileBill.class);
        TableInfoHelper.initTableInfo(assistant, EmsReconcileItem.class);
        TableInfoHelper.initTableInfo(assistant, EmsIntakeRecord.class);
    }

    @BeforeEach
    void setUp() {
        billMapper = mock(EmsReconcileBillMapper.class);
        itemMapper = mock(EmsReconcileItemMapper.class);
        intakeMapper = mock(EmsIntakeRecordMapper.class);
        service = new EmsReconcileServiceImpl(billMapper, itemMapper, intakeMapper);
    }

    // ==================== 重量容差口径 ====================

    @Test
    @DisplayName("重量绝对差 0.5kg 以内判一致")
    void resolveDiffTypeToleranceByAbsolute() {
        assertEquals(EmsReconcileItem.DIFF_MATCH,
                EmsReconcileServiceImpl.resolveDiffType(new BigDecimal("10.4"), new BigDecimal("10.0")));
    }

    @Test
    @DisplayName("重量相对差 10% 以内判一致（超过 0.5kg 但比例合规）")
    void resolveDiffTypeToleranceByRate() {
        assertEquals(EmsReconcileItem.DIFF_MATCH,
                EmsReconcileServiceImpl.resolveDiffType(new BigDecimal("22.0"), new BigDecimal("20.4")));
    }

    @Test
    @DisplayName("重量超出容差判重量差异")
    void resolveDiffTypeWeightDiff() {
        assertEquals(EmsReconcileItem.DIFF_WEIGHT,
                EmsReconcileServiceImpl.resolveDiffType(new BigDecimal("30.0"), new BigDecimal("20.0")));
    }

    @Test
    @DisplayName("任一侧缺重量不判差异")
    void resolveDiffTypeMissingWeight() {
        assertEquals(EmsReconcileItem.DIFF_MATCH,
                EmsReconcileServiceImpl.resolveDiffType(null, new BigDecimal("20.0")));
        assertEquals(EmsReconcileItem.DIFF_MATCH,
                EmsReconcileServiceImpl.resolveDiffType(new BigDecimal("20.0"), null));
    }

    // ==================== 导入与匹配 ====================

    @Test
    @DisplayName("导入：命中一致 + 重量差异 + 仅账单 + 反查仅系统，四类计数正确")
    void importBillClassifiesAllDiffTypes() {
        when(billMapper.selectCount(any())).thenReturn(0L);
        EmsReconcileImportDTO dto = dto("2027-01",
                line("EMS-OK", "10.2", "18.00"),
                line("EMS-HEAVY", "30.0", "68.00"),
                line("EMS-GHOST", "5.0", "12.00"));
        // 系统侧：前两票有收件记录（重量 10.0 / 20.0），第三票没有
        EmsIntakeRecord ok = intake("EMS-OK", "10.0", 1);
        EmsIntakeRecord heavy = intake("EMS-HEAVY", "20.0", 2);
        EmsIntakeRecord missingInBill = intake("EMS-VOID", "8.0", 1);
        // 逐票查询：按运单号区分（selectOne 反复调用，用连续返回值）
        when(intakeMapper.selectOne(any())).thenReturn(ok, heavy, null);
        // 账期内收件：除账单里的两票外还有一票没进账单
        when(intakeMapper.selectList(any())).thenReturn(List.of(ok, heavy, missingInBill));

        EmsReconcileBill bill = service.importBill(dto, OPERATOR);

        assertEquals(3, bill.getTotalCount());
        assertEquals(0, new BigDecimal("98.00").compareTo(bill.getTotalAmount()));
        assertEquals(2, bill.getSystemCount());
        assertEquals(1, bill.getMatchCount());
        assertEquals(3, bill.getDiffCount());
        assertEquals(EmsReconcileBill.STATUS_RECONCILED, bill.getStatus());
        assertEquals("RC202701001", bill.getBillNo());

        List<EmsReconcileItem> inserted = captureInsertedItems(4);
        assertEquals(EmsReconcileItem.DIFF_MATCH, inserted.get(0).getDiffType());
        assertEquals(EmsReconcileItem.DIFF_WEIGHT, inserted.get(1).getDiffType());
        assertEquals(EmsReconcileItem.DIFF_BILL_ONLY, inserted.get(2).getDiffType());
        assertEquals(0, inserted.get(2).getSystemFound());
        assertEquals(EmsReconcileItem.DIFF_SYSTEM_ONLY, inserted.get(3).getDiffType());
        assertEquals("EMS-VOID", inserted.get(3).getWaybillNo());
        verify(billMapper).updateById(any(EmsReconcileBill.class));
    }

    @Test
    @DisplayName("导入：同渠道同账期已有有效账单时拒绝")
    void importRejectsDuplicateMonth() {
        when(billMapper.selectCount(any())).thenReturn(1L);
        XfException e = assertThrows(XfException.class,
                () -> service.importBill(dto("2027-02", line("EMS-1", "1.0", "10")), OPERATOR));
        assertTrue(e.getMessage().contains("已有对账单"));
        verify(billMapper, never()).insert(any(EmsReconcileBill.class));
    }

    @Test
    @DisplayName("导入：账期格式非法时报错")
    void importRejectsBadMonth() {
        XfException e = assertThrows(XfException.class,
                () -> service.importBill(dto("2027-13", line("EMS-1", "1.0", "10")), OPERATOR));
        assertTrue(e.getMessage().contains("账期"));
    }

    @Test
    @DisplayName("导入：明细全是空运单号时拒绝")
    void importRejectsEmptyLines() {
        XfException e = assertThrows(XfException.class,
                () -> service.importBill(dto("2027-03", line("  ", "1.0", "10")), OPERATOR));
        assertTrue(e.getMessage().contains("有效运单号"));
    }

    // ==================== 差异处理 ====================

    @Test
    @DisplayName("差异处理：一致的票不允许处理")
    void handleRejectsMatchedItem() {
        EmsReconcileItem item = item(EmsReconcileItem.DIFF_MATCH, EmsReconcileItem.HANDLE_PENDING);
        when(itemMapper.selectById(1L)).thenReturn(item);
        XfException e = assertThrows(XfException.class,
                () -> service.handleItem(1L, EmsReconcileItem.HANDLE_DONE, "x", OPERATOR));
        assertTrue(e.getMessage().contains("不需要处理"));
    }

    @Test
    @DisplayName("差异处理：账单已确认后不能再改")
    void handleRejectsAfterConfirm() {
        EmsReconcileItem item = item(EmsReconcileItem.DIFF_BILL_ONLY, EmsReconcileItem.HANDLE_PENDING);
        when(itemMapper.selectById(2L)).thenReturn(item);
        EmsReconcileBill confirmed = bill(EmsReconcileBill.STATUS_CONFIRMED);
        when(billMapper.selectById(BILL_ID)).thenReturn(confirmed);
        XfException e = assertThrows(XfException.class,
                () -> service.handleItem(2L, EmsReconcileItem.HANDLE_DONE, "x", OPERATOR));
        assertTrue(e.getMessage().contains("已确认"));
    }

    @Test
    @DisplayName("差异处理：未确认账单可标记已忽略")
    void handleMarksIgnored() {
        EmsReconcileItem item = item(EmsReconcileItem.DIFF_SYSTEM_ONLY, EmsReconcileItem.HANDLE_PENDING);
        when(itemMapper.selectById(3L)).thenReturn(item);
        when(billMapper.selectById(BILL_ID)).thenReturn(bill(EmsReconcileBill.STATUS_RECONCILED));
        assertTrue(service.handleItem(3L, EmsReconcileItem.HANDLE_IGNORED, "渠道确认漏计费", OPERATOR));
        assertEquals(EmsReconcileItem.HANDLE_IGNORED, item.getHandleStatus());
        assertEquals("渠道确认漏计费", item.getHandleRemark());
        assertEquals(OPERATOR, item.getHandleBy());
    }

    // ==================== 状态机 ====================

    @Test
    @DisplayName("确认：还有未处理差异时拒绝并给出条数")
    void confirmRejectsPendingDiff() {
        when(billMapper.selectById(BILL_ID)).thenReturn(bill(EmsReconcileBill.STATUS_RECONCILED));
        when(itemMapper.selectCount(any())).thenReturn(2L);
        XfException e = assertThrows(XfException.class,
                () -> service.confirmBill(BILL_ID, OPERATOR));
        assertTrue(e.getMessage().contains("2 条差异未处理"));
        verify(billMapper, never()).updateById(any(EmsReconcileBill.class));
    }

    @Test
    @DisplayName("确认：差异处理完后置已确认")
    void confirmWhenNoPendingDiff() {
        EmsReconcileBill pending = bill(EmsReconcileBill.STATUS_RECONCILED);
        when(billMapper.selectById(BILL_ID)).thenReturn(pending);
        when(itemMapper.selectCount(any())).thenReturn(0L);
        assertTrue(service.confirmBill(BILL_ID, OPERATOR));
        assertEquals(EmsReconcileBill.STATUS_CONFIRMED, pending.getStatus());
        assertEquals(OPERATOR, pending.getConfirmBy());
        verify(billMapper).updateById(pending);
    }

    @Test
    @DisplayName("结算：未确认时拒绝")
    void settleRejectsUnconfirmed() {
        when(billMapper.selectById(BILL_ID)).thenReturn(bill(EmsReconcileBill.STATUS_RECONCILED));
        XfException e = assertThrows(XfException.class,
                () -> service.settleBill(BILL_ID, OPERATOR));
        assertTrue(e.getMessage().contains("已确认"));
    }

    @Test
    @DisplayName("结算：已确认可结算")
    void settleWhenConfirmed() {
        EmsReconcileBill confirmed = bill(EmsReconcileBill.STATUS_CONFIRMED);
        when(billMapper.selectById(BILL_ID)).thenReturn(confirmed);
        assertTrue(service.settleBill(BILL_ID, OPERATOR));
        assertEquals(EmsReconcileBill.STATUS_SETTLED, confirmed.getStatus());
        assertEquals(OPERATOR, confirmed.getSettleBy());
    }

    @Test
    @DisplayName("作废：已结算账单拒绝作废")
    void voidRejectsSettled() {
        when(billMapper.selectById(BILL_ID)).thenReturn(bill(EmsReconcileBill.STATUS_SETTLED));
        XfException e = assertThrows(XfException.class,
                () -> service.voidBill(BILL_ID, "测试作废", OPERATOR));
        assertTrue(e.getMessage().contains("不允许作废"));
    }

    @Test
    @DisplayName("作废：原因必填")
    void voidRequiresReason() {
        XfException e = assertThrows(XfException.class,
                () -> service.voidBill(BILL_ID, "   ", OPERATOR));
        assertTrue(e.getMessage().contains("作废原因"));
    }

    @Test
    @DisplayName("作废：明细清空、账单置已作废并留原因")
    void voidClearsItems() {
        EmsReconcileBill reconciled = bill(EmsReconcileBill.STATUS_RECONCILED);
        when(billMapper.selectById(BILL_ID)).thenReturn(reconciled);
        EmsReconcileItem first = item(EmsReconcileItem.DIFF_BILL_ONLY, EmsReconcileItem.HANDLE_PENDING);
        first.setId(11L);
        EmsReconcileItem second = item(EmsReconcileItem.DIFF_SYSTEM_ONLY, EmsReconcileItem.HANDLE_PENDING);
        second.setId(12L);
        when(itemMapper.selectList(any())).thenReturn(List.of(first, second));

        assertTrue(service.voidBill(BILL_ID, "渠道账单作废", OPERATOR));
        verify(itemMapper).deleteById(11L);
        verify(itemMapper).deleteById(12L);
        assertEquals(EmsReconcileBill.STATUS_VOID, reconciled.getStatus());
        assertEquals("渠道账单作废", reconciled.getVoidReason());
        assertEquals(OPERATOR, reconciled.getVoidBy());
    }

    @Test
    @DisplayName("重新匹配：已作废账单拒绝")
    void reReconcileRejectsVoided() {
        when(billMapper.selectById(BILL_ID)).thenReturn(bill(EmsReconcileBill.STATUS_VOID));
        XfException e = assertThrows(XfException.class,
                () -> service.reReconcile(BILL_ID, OPERATOR));
        assertTrue(e.getMessage().contains("已作废"));
    }

    // ==================== 夹具 ====================

    private EmsReconcileImportDTO dto(String month, EmsReconcileImportDTO.Line... lines) {
        EmsReconcileImportDTO dto = new EmsReconcileImportDTO();
        dto.setProviderCode("SF");
        dto.setProviderName("顺丰速运");
        dto.setBillMonth(month);
        dto.setItems(new ArrayList<>(List.of(lines)));
        return dto;
    }

    private EmsReconcileImportDTO.Line line(String waybillNo, String weight, String amount) {
        EmsReconcileImportDTO.Line line = new EmsReconcileImportDTO.Line();
        line.setWaybillNo(waybillNo);
        line.setWeight(new BigDecimal(weight));
        line.setAmount(new BigDecimal(amount));
        return line;
    }

    private EmsIntakeRecord intake(String waybillNo, String weight, int pieceCount) {
        EmsIntakeRecord record = new EmsIntakeRecord();
        record.setWaybillNo(waybillNo);
        record.setGrossWeight(new BigDecimal(weight));
        record.setPieceCount(pieceCount);
        return record;
    }

    private EmsReconcileBill bill(int status) {
        EmsReconcileBill bill = new EmsReconcileBill();
        bill.setId(BILL_ID);
        bill.setBillNo("RC202701001");
        bill.setBillMonth("2027-01");
        bill.setProviderCode("SF");
        bill.setStatus(status);
        return bill;
    }

    private EmsReconcileItem item(int diffType, int handleStatus) {
        EmsReconcileItem item = new EmsReconcileItem();
        item.setId(1L);
        item.setBillId(BILL_ID);
        item.setWaybillNo("EMS-1");
        item.setDiffType(diffType);
        item.setHandleStatus(handleStatus);
        return item;
    }

    /** 收集本次插入的明细（按插入顺序） */
    private List<EmsReconcileItem> captureInsertedItems(int expected) {
        ArgumentCaptor<EmsReconcileItem> captor = ArgumentCaptor.forClass(EmsReconcileItem.class);
        verify(itemMapper, org.mockito.Mockito.times(expected)).insert(captor.capture());
        return captor.getAllValues();
    }
}
