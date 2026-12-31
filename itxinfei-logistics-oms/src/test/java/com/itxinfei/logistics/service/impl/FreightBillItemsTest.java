/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：应收账单分项与总额口径测试（FEAT-014）
 */
package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.common.CustomIdGenerator;
import com.itxinfei.logistics.entity.FreightBill;
import com.itxinfei.logistics.entity.OrderFee;
import com.itxinfei.logistics.entity.SettlementOrder;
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
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * FEAT-014 账单分项口径测试（用户 2026-12-18 拍板 A：附加费计入总额）。
 *
 * <p>守住的规则：</p>
 * <ol>
 *   <li><b>总额 = 明细合计</b>：totalAmount 必须等于 freight + pickup + delivery + valueAdded
 *       （backlog 验收①）；四项缺一不可，且全部落库为账单快照。</li>
 *   <li><b>分项来源唯一</b>：freight=Σ归集结算单 receivable_amount；三类附加=Σ oms_order_fee
 *       按 fee_code 归类（PICKUP/DELIVERY/其余），不读配置表，补录与比例项一视同仁。</li>
 *   <li><b>账期固化</b>：出账后即使再加附加费，账单数字不变（reconcile 里体现为 surchargeChanged=true、diff≠0）。</li>
 *   <li><b>幂等不破坏</b>：同客户同账期已有未核销账单仍拒绝重复生成。</li>
 * </ol>
 *
 * <p>实现说明：MyBatis-Plus 的链式查询（lambdaQuery/lambdaUpdate）在纯 Mockito 下无法执行
 * （执行时要从 mapper Bean 取 sqlSessionFactory），故被测服务用 spy，
 * 只覆写「查结算单 / 查附加费 / 回写 bill_id」三个无副作用的数据出入口，
 * 其余为真实生产代码路径。</p>
 */
@DisplayName("应收账单分项与总额口径")
public class FreightBillItemsTest {

    private static final String CUSTOMER_ID = "2001";
    private static final LocalDate START = LocalDate.of(2026, 12, 1);
    private static final LocalDate END = LocalDate.of(2026, 12, 31);

    private FreightBillMapper billMapper;
    private FreightBillServiceImpl service;

    @BeforeAll
    static void initTableMeta() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, FreightBill.class);
        TableInfoHelper.initTableInfo(assistant, SettlementOrder.class);
        TableInfoHelper.initTableInfo(assistant, OrderFee.class);
    }

    @BeforeEach
    void setUp() {
        billMapper = mock(FreightBillMapper.class);
        when(billMapper.selectCount(any())).thenReturn(0L);
        when(billMapper.insert(any(FreightBill.class))).thenReturn(1);

        service = spy(new FreightBillServiceImpl());
        ReflectionTestUtils.setField(service, "baseMapper", billMapper);
        ReflectionTestUtils.setField(service, "settlementOrderService", mock(ISettlementOrderService.class));
        ReflectionTestUtils.setField(service, "orderFeeService", mock(IOrderFeeService.class));
        ReflectionTestUtils.setField(service, "carrierPayableService", mock(ICarrierPayableService.class));
        ReflectionTestUtils.setField(service, "exceptionClaimService", mock(IExceptionClaimService.class));
        // FEAT-003（b0073fd9）后 reconcile 会经 orderMapper.selectBatchIds 取订单计价依据，
        // 本测试不关注 priceSources，注入 mock 并返回空列表避免 for 循环 NPE
        com.itxinfei.logistics.mapper.OrderMapper orderMapperMock = mock(com.itxinfei.logistics.mapper.OrderMapper.class);
        when(orderMapperMock.selectBatchIds(any())).thenReturn(List.of());
        ReflectionTestUtils.setField(service, "orderMapper", orderMapperMock);

        CustomIdGenerator idGenerator = mock(CustomIdGenerator.class);
        when(idGenerator.nextId(any())).thenReturn(8888L);
        ReflectionTestUtils.setField(service, "idGenerator", idGenerator);
        ReflectionTestUtils.setField(service, "billDueDays", 30);

        // 数据出入口统一由具体用例覆写；默认空，避免未经 stub 走到 MP 链式查询
        doReturn(Collections.emptyList()).when(service)
                .listSettleableSettlements(any(), any(), any());
        doReturn(Collections.emptyList()).when(service).listOrderFees(any());
        doReturn(Collections.emptyList()).when(service).listCompensatedClaims(any());
        doNothing().when(service).writeBackBillIds(any(), any(), any());
    }

    // ==================== helpers ====================

    private SettlementOrder settlement(Long orderId, String receivable) {
        SettlementOrder s = new SettlementOrder();
        s.setId(orderId);
        s.setOrderId(orderId);
        s.setReceivableAmount(new BigDecimal(receivable));
        return s;
    }

    private OrderFee fee(String orderId, String feeCode, String amount) {
        OrderFee f = new OrderFee();
        f.setOrderId(orderId);
        f.setFeeCode(feeCode);
        f.setAmount(new BigDecimal(amount));
        return f;
    }

    private void mockSettlements(List<SettlementOrder> list) {
        doReturn(list).when(service).listSettleableSettlements(CUSTOMER_ID, START, END);
    }

    private void mockFees(List<OrderFee> list) {
        doReturn(list).when(service).listOrderFees(any());
    }

    // ==================== generate ====================

    @Test
    @DisplayName("总额=四类分项之和：运费150+取件10+派送8+增值37.5=205.5")
    public void testTotalEqualsSumOfFourItems() {
        mockSettlements(Arrays.asList(settlement(1001L, "100.00"), settlement(1002L, "50.00")));
        mockFees(Arrays.asList(
                fee("1001", "PICKUP", "10.00"),
                fee("1001", "DELIVERY", "8.00"),
                fee("1002", "FUEL", "17.50"),
                fee("1002", "OVERWEIGHT", "20.00")));

        FreightBill bill = service.generate(CUSTOMER_ID, START, END, 1L, "顺丰速运");

        assertNotNull(bill);
        assertEquals(0, new BigDecimal("150.00").compareTo(bill.getFreightAmount()));
        assertEquals(0, new BigDecimal("10.00").compareTo(bill.getPickupAmount()));
        assertEquals(0, new BigDecimal("8.00").compareTo(bill.getDeliveryAmount()));
        assertEquals(0, new BigDecimal("37.50").compareTo(bill.getValueAddedAmount()));
        // 验收①：总额 = 明细合计
        assertEquals(0, new BigDecimal("205.50").compareTo(bill.getTotalAmount()));
        assertEquals(0, bill.getFreightAmount().add(bill.getPickupAmount())
                .add(bill.getDeliveryAmount()).add(bill.getValueAddedAmount())
                .compareTo(bill.getTotalAmount()));

        // FEAT-014 数据契约：账单类型/对手方/到期日
        assertEquals(FreightBill.BILL_TYPE_RECEIVABLE, bill.getBillType());
        assertEquals("顺丰速运", bill.getCounterparty());
        assertEquals(END.plusDays(30), bill.getDueDate());
    }

    @Test
    @DisplayName("无附加费时三项为0，总额=Σ结算单应收（旧口径兼容）")
    public void testNoSurchargeKeepsOldTotal() {
        mockSettlements(Collections.singletonList(settlement(1001L, "100.00")));
        mockFees(Collections.emptyList());

        FreightBill bill = service.generate(CUSTOMER_ID, START, END, 1L, null);

        assertNotNull(bill);
        assertEquals(0, BigDecimal.ZERO.compareTo(bill.getPickupAmount()));
        assertEquals(0, BigDecimal.ZERO.compareTo(bill.getDeliveryAmount()));
        assertEquals(0, BigDecimal.ZERO.compareTo(bill.getValueAddedAmount()));
        assertEquals(0, new BigDecimal("100.00").compareTo(bill.getTotalAmount()));
        // 对手方缺省回落 customer_id，不臆造名称
        assertEquals(CUSTOMER_ID, bill.getCounterparty());
    }

    @Test
    @DisplayName("人工补录的附加费同样计入（不区分自动/人工来源）")
    public void testManualFeeCounted() {
        mockSettlements(Collections.singletonList(settlement(1001L, "100.00")));
        OrderFee manual = fee("1001", "WAIT", "30.00");
        manual.setSource(OrderFee.SOURCE_MANUAL);
        mockFees(Collections.singletonList(manual));

        FreightBill bill = service.generate(CUSTOMER_ID, START, END, 1L, null);

        assertEquals(0, new BigDecimal("30.00").compareTo(bill.getValueAddedAmount()));
        assertEquals(0, new BigDecimal("130.00").compareTo(bill.getTotalAmount()));
    }

    @Test
    @DisplayName("幂等：同客户同账期已有未核销账单返回 null，不落库")
    public void testIdempotentReject() {
        // 两次 selectCount 分别对应 generate 的两道闸口，顺序固定：
        // ① 锁定校验（《139》，须为 0）→ ② 幂等存在性（本用例要 1）。
        // 早先写成 thenReturn(1L) 一把梭，锁定闸口被误判为「已关账」而抛 XfException。
        when(billMapper.selectCount(any())).thenReturn(0L, 1L);

        FreightBill bill = service.generate(CUSTOMER_ID, START, END, 1L, null);

        assertNull(bill);
        verify(billMapper, never()).insert(any(FreightBill.class));
    }

    // ==================== reconcile ====================

    private FreightBill billSnapshot() {
        FreightBill bill = new FreightBill();
        bill.setId(8888L);
        bill.setTotalAmount(new BigDecimal("205.50"));
        bill.setFreightAmount(new BigDecimal("150.00"));
        bill.setPickupAmount(new BigDecimal("10.00"));
        bill.setDeliveryAmount(new BigDecimal("8.00"));
        bill.setValueAddedAmount(new BigDecimal("37.50"));
        when(billMapper.selectById(8888L)).thenReturn(bill);
        return bill;
    }

    @Test
    @DisplayName("对账：账单快照与当前附加费一致时 diff=0，surchargeChanged=false")
    public void testReconcileNoDiff() {
        billSnapshot();
        doReturn(Arrays.asList(settlement(1001L, "100.00"), settlement(1002L, "50.00")))
                .when(service).listSettlements(8888L);
        mockFees(Arrays.asList(
                fee("1001", "PICKUP", "10.00"),
                fee("1001", "DELIVERY", "8.00"),
                fee("1002", "FUEL", "17.50"),
                fee("1002", "OVERWEIGHT", "20.00")));

        Map<String, Object> vo = service.reconcile(8888L);

        assertNotNull(vo);
        assertEquals(0, BigDecimal.ZERO.compareTo((BigDecimal) vo.get("diff")));
        assertFalse((Boolean) vo.get("surchargeChanged"));
        assertEquals(0, new BigDecimal("55.50").compareTo((BigDecimal) vo.get("surchargeCurrent")));
    }

    @Test
    @DisplayName("对账：出账后补录附加费 → diff≠0 且 surchargeChanged=true（差异需人工标原因）")
    public void testReconcileDetectsSurchargeChange() {
        billSnapshot();
        doReturn(Arrays.asList(settlement(1001L, "100.00"), settlement(1002L, "50.00")))
                .when(service).listSettlements(8888L);
        // 出账后订单 1002 又被补录 20 元等候费
        mockFees(Arrays.asList(
                fee("1001", "PICKUP", "10.00"),
                fee("1001", "DELIVERY", "8.00"),
                fee("1002", "FUEL", "17.50"),
                fee("1002", "OVERWEIGHT", "20.00"),
                fee("1002", "WAIT", "20.00")));

        Map<String, Object> vo = service.reconcile(8888L);

        assertEquals(0, new BigDecimal("-20.00").compareTo((BigDecimal) vo.get("diff")));
        assertEquals(Boolean.TRUE, vo.get("surchargeChanged"));
    }
}
