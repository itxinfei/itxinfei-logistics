/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：对账单导出口径测试（FEAT-014 验收②：可导出 + 差异行带原因标记）
 */
package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.common.CustomIdGenerator;
import com.itxinfei.logistics.entity.ExportLog;
import com.itxinfei.logistics.entity.FreightBill;
import com.itxinfei.logistics.entity.SettlementOrder;
import com.itxinfei.logistics.mapper.ExportLogMapper;
import com.itxinfei.logistics.mapper.FreightBillMapper;
import com.itxinfei.logistics.service.ICarrierPayableService;
import com.itxinfei.logistics.service.IExceptionClaimService;
import com.itxinfei.logistics.service.IOrderFeeService;
import com.itxinfei.logistics.service.ISettlementOrderService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * FEAT-014 验收②：对账单可导出、差异行有原因标记。
 *
 * <p>守住的规则：</p>
 * <ol>
 *   <li><b>结构</b>：首行必须是账单头（承载分项/总额/状态），其后每张归集结算单一明细行；
 *       无明细的账单只有头行，仍算可导出。</li>
 *   <li><b>差异标记</b>：账单快照与「Σ结算单应收 + 当前附加费」不一致时，行级必须带
 *       差异金额 + 人工标记的原因/说明；一致时为 0.00 且不伪造原因。</li>
 *   <li><b>留痕</b>：每次导出落 oms_export_log（bizType=FREIGHT_BILL_STATEMENT、列白名单、行数、操作人）。</li>
 * </ol>
 */
@DisplayName("对账单导出（含差异原因标记）")
public class FreightBillStatementExportTest {

    private static final Long BILL_ID = 8888L;
    private static final Long OPERATOR = 42L;

    private FreightBillMapper billMapper;
    private ExportLogMapper exportLogMapper;
    private FreightBillServiceImpl service;

    @BeforeAll
    static void initTableMeta() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, FreightBill.class);
        TableInfoHelper.initTableInfo(assistant, SettlementOrder.class);
    }

    @BeforeEach
    void setUp() {
        billMapper = mock(FreightBillMapper.class);
        exportLogMapper = mock(ExportLogMapper.class);
        when(exportLogMapper.insert(any(ExportLog.class))).thenReturn(1);

        CustomIdGenerator idGenerator = mock(CustomIdGenerator.class);
        when(idGenerator.nextId(any())).thenReturn(9999L);

        service = spy(new FreightBillServiceImpl());
        ReflectionTestUtils.setField(service, "baseMapper", billMapper);
        ReflectionTestUtils.setField(service, "exportLogMapper", exportLogMapper);
        ReflectionTestUtils.setField(service, "idGenerator", idGenerator);
        ReflectionTestUtils.setField(service, "settlementOrderService", mock(ISettlementOrderService.class));
        ReflectionTestUtils.setField(service, "orderFeeService", mock(IOrderFeeService.class));
        ReflectionTestUtils.setField(service, "carrierPayableService", mock(ICarrierPayableService.class));
        ReflectionTestUtils.setField(service, "exceptionClaimService", mock(IExceptionClaimService.class));

        // MP 链式查询在纯 Mockito 下不可执行，统一覆写数据出入口
        doReturn(Collections.emptyList()).when(service).listOrderFees(any());
    }

    private FreightBill bill(String total, String diffReason) {
        FreightBill b = new FreightBill();
        b.setId(BILL_ID);
        b.setBillNo("FB" + BILL_ID);
        b.setStatus(FreightBill.STATUS_CONFIRMED);
        b.setPeriodStart(LocalDate.of(2026, 12, 1));
        b.setPeriodEnd(LocalDate.of(2026, 12, 31));
        b.setTotalAmount(new BigDecimal(total));
        b.setFreightAmount(new BigDecimal("150.00"));
        b.setPickupAmount(new BigDecimal("10.00"));
        b.setDeliveryAmount(new BigDecimal("8.00"));
        b.setValueAddedAmount(new BigDecimal("37.50"));
        b.setDiffReason(diffReason);
        b.setDiffNote("客户已确认补录");
        when(billMapper.selectById(BILL_ID)).thenReturn(b);
        return b;
    }

    private SettlementOrder settlement(Long orderId, String receivable) {
        SettlementOrder s = new SettlementOrder();
        s.setId(orderId);
        s.setOrderId(orderId);
        s.setSettlementNo("SO" + orderId);
        s.setReceivableAmount(new BigDecimal(receivable));
        s.setPeriodStart(LocalDate.of(2026, 12, 1));
        s.setPeriodEnd(LocalDate.of(2026, 12, 31));
        return s;
    }

    private com.itxinfei.logistics.entity.OrderFee fee(String orderId, String feeCode, String amount) {
        com.itxinfei.logistics.entity.OrderFee f = new com.itxinfei.logistics.entity.OrderFee();
        f.setOrderId(orderId);
        f.setFeeCode(feeCode);
        f.setAmount(new BigDecimal(amount));
        return f;
    }

    @Test
    @DisplayName("导出结构：首行=账单头，其后每张结算单一明细行")
    public void testExportShape() {
        bill("205.50", null);
        doReturn(Arrays.asList(settlement(1001L, "100.00"), settlement(1002L, "50.00")))
                .when(service).listSettlements(BILL_ID);

        List<Map<String, Object>> rows = service.exportRows(BILL_ID, OPERATOR);

        assertNotNull(rows);
        assertEquals(3, rows.size());
        assertEquals("账单头", rows.get(0).get("行类型"));
        assertEquals("FB" + BILL_ID, rows.get(0).get("账单号"));
        assertEquals("结算单", rows.get(1).get("行类型"));
        assertEquals("SO1001", rows.get(1).get("结算单号"));
        assertEquals("结算单", rows.get(2).get("行类型"));
        // 头行带分项与状态文案
        assertEquals("150.00", rows.get(0).get("基础运费(元)"));
        assertEquals(labelOf(FreightBill.STATUS_CONFIRMED), rows.get(0).get("状态"));
    }

    @Test
    @DisplayName("无差异：差异列为 0.00，不伪造原因")
    public void testNoDiff() {
        bill("205.50", null);
        doReturn(Arrays.asList(settlement(1001L, "100.00"), settlement(1002L, "50.00")))
                .when(service).listSettlements(BILL_ID);
        // 当前附加费与账单快照一致（10+8+37.50）
        doReturn(Arrays.asList(fee("1001", "PICKUP", "10.00"), fee("1001", "DELIVERY", "8.00"),
                fee("1002", "FUEL", "17.50"), fee("1002", "OVERWEIGHT", "20.00")))
                .when(service).listOrderFees(any());

        List<Map<String, Object>> rows = service.exportRows(BILL_ID, OPERATOR);

        assertEquals("0.00", rows.get(0).get("差异(元)"));
        assertEquals("", rows.get(0).get("差异原因"));
        assertEquals("0.00", rows.get(1).get("差异(元)"));
    }

    @Test
    @DisplayName("有差异：行级带差异金额与人工标记的原因/说明")
    public void testDiffCarriesReason() {
        bill("205.50", "SURCHARGE_ADDED");
        doReturn(Arrays.asList(settlement(1001L, "100.00"), settlement(1002L, "50.00")))
                .when(service).listSettlements(BILL_ID);
        // 出账后又补录 20 元附加费 → 当前附加费比快照多 20
        doReturn(Arrays.asList(fee("1001", "PICKUP", "10.00"), fee("1001", "DELIVERY", "8.00"),
                fee("1002", "FUEL", "17.50"), fee("1002", "OVERWEIGHT", "20.00"),
                fee("1002", "WAIT", "20.00"))).when(service).listOrderFees(any());

        List<Map<String, Object>> rows = service.exportRows(BILL_ID, OPERATOR);

        // diff = 205.50 − 150.00 − 75.50 = -20.00
        assertEquals("-20.00", rows.get(0).get("差异(元)"));
        assertEquals("SURCHARGE_ADDED", rows.get(0).get("差异原因"));
        assertEquals("客户已确认补录", rows.get(0).get("差异说明"));
        // 明细行同样携带差异标记（行级不另造口径）
        assertEquals("-20.00", rows.get(1).get("差异(元)"));
        assertEquals("SURCHARGE_ADDED", rows.get(1).get("差异原因"));
    }

    @Test
    @DisplayName("留痕：导出落 oms_export_log（bizType/列白名单/行数/操作人）")
    public void testExportAuditLog() {
        bill("205.50", null);
        doReturn(Collections.singletonList(settlement(1001L, "150.00")))
                .when(service).listSettlements(BILL_ID);

        service.exportRows(BILL_ID, OPERATOR);

        ArgumentCaptor<ExportLog> captor = ArgumentCaptor.forClass(ExportLog.class);
        verify(exportLogMapper).insert(captor.capture());
        ExportLog log = captor.getValue();
        assertEquals(ExportLog.BIZ_FREIGHT_BILL_STATEMENT, log.getBizType());
        assertEquals("EX" + 9999L, log.getExportNo());
        assertEquals(OPERATOR, log.getOperatorId());
        assertEquals(2, log.getRowCount());
        assertTrue(log.getColumnWhitelist().contains("差异原因"));
        assertTrue(log.getQueryParams().contains("billId=" + BILL_ID));
    }

    @Test
    @DisplayName("账单不存在返回 null，不留痕")
    public void testMissingBillReturnsNull() {
        when(billMapper.selectById(BILL_ID)).thenReturn(null);

        assertNull(service.exportRows(BILL_ID, OPERATOR));
        verify(exportLogMapper, org.mockito.Mockito.never()).insert(any(ExportLog.class));
    }

    private String labelOf(int status) {
        return switch (status) {
            case 0 -> "待确认";
            case 1 -> "已确认";
            case 2 -> "已核销";
            case 3 -> "已作废";
            default -> "争议中";
        };
    }
}
