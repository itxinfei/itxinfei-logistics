/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：签收自动生成应收（FIN-001）幂等与口径测试
 */
package com.itxinfei.logistics.service.impl;

import com.itxinfei.logistics.common.CustomIdGenerator;
import com.itxinfei.logistics.entity.FreightDetail;
import com.itxinfei.logistics.entity.Order;
import com.itxinfei.logistics.entity.SettlementOrder;
import com.itxinfei.logistics.service.IFreightDetailService;
import com.itxinfei.logistics.service.IOrderService;
import com.itxinfei.logistics.service.IReceiptSuspenseService;
import com.itxinfei.logistics.service.ISettlementOrderService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * FIN-001「签收自动生成应收」口径测试（2026-12-19 补，此前只有代码没有用例）。
 *
 * <p>守住的规则：</p>
 * <ol>
 *   <li><b>幂等</b>：结算单已存在（重复交付事件/重复状态更新）直接返回，不重复写明细与结算单；</li>
 *   <li><b>不落脏数据</b>：订单 id 非法或订单不存在时跳过，一行都不写；</li>
 *   <li><b>口径</b>：应收金额＝订单金额（amount 为空按 0），方向＝应收，状态＝待对账，
 *       结算对象＝订单 memberId，散客落 GUEST_OBJECT_ID 兜底；</li>
 *   <li><b>明细去重</b>：同订单同费用项（运费）已有明细则不重复插入，结算单照常生成；</li>
 *   <li><b>并发兜底</b>：撞 uk_order_id 的 DuplicateKeyException 视为幂等路径，回查既有单后正常返回。</li>
 * </ol>
 *
 * <p>实现说明：服务内部用 MyBatis-Plus 链式查询，纯 Mockito 下不可执行，
 * 因此四个依赖全部 mock 掉，只验证编排与写入内容；事务/回滚由 REQUIRES_NEW 声明保证，不在此断言。</p>
 */
@DisplayName("签收自动生成应收")
public class SettlementServiceImplTest {

    private static final Long ORDER_ID = 880001L;
    private static final Long TRANSPORT_ORDER_ID = 990001L;
    private static final Long SETTLEMENT_ID = 700001L;

    private ISettlementOrderService settlementOrderService;
    private IFreightDetailService freightDetailService;
    private IOrderService orderService;
    private CustomIdGenerator idGenerator;
    private IReceiptSuspenseService receiptSuspenseService;
    private SettlementServiceImpl service;

    @BeforeEach
    void setUp() {
        settlementOrderService = mock(ISettlementOrderService.class);
        freightDetailService = mock(IFreightDetailService.class);
        orderService = mock(IOrderService.class);
        idGenerator = mock(CustomIdGenerator.class);
        receiptSuspenseService = mock(IReceiptSuspenseService.class);
        // 默认无回单挂账：既有用例聚焦结算口径本身，阻断路径用专门用例覆盖
        when(receiptSuspenseService.hasBlocking(ORDER_ID)).thenReturn(false);
        service = new SettlementServiceImpl();
        ReflectionTestUtils.setField(service, "settlementOrderService", settlementOrderService);
        ReflectionTestUtils.setField(service, "freightDetailService", freightDetailService);
        ReflectionTestUtils.setField(service, "orderService", orderService);
        ReflectionTestUtils.setField(service, "idGenerator", idGenerator);
        ReflectionTestUtils.setField(service, "receiptSuspenseService", receiptSuspenseService);
    }

    @Test
    @DisplayName("首次签收：写一条运费明细 + 生成待对账应收结算单")
    void firstDelivery_writesDetailAndSettlement() {
        when(settlementOrderService.getOne(any())).thenReturn(null);
        when(orderService.getById(any(java.io.Serializable.class))).thenReturn(order(3001L, new BigDecimal("128.50")));
        when(freightDetailService.getOne(any())).thenReturn(null);
        when(idGenerator.nextId(any())).thenReturn(SETTLEMENT_ID);

        service.settle(String.valueOf(ORDER_ID), String.valueOf(TRANSPORT_ORDER_ID));

        ArgumentCaptor<FreightDetail> detailCaptor = ArgumentCaptor.forClass(FreightDetail.class);
        verify(freightDetailService).save(detailCaptor.capture());
        FreightDetail detail = detailCaptor.getValue();
        assertEquals(ORDER_ID, detail.getOrderId(), "明细挂订单");
        assertEquals(TRANSPORT_ORDER_ID, detail.getTransportOrderId(), "明细挂运单");
        assertEquals(FreightDetail.FEE_ITEM_FREIGHT, detail.getFeeItem(), "费用项=运费");
        assertEquals(new BigDecimal("128.50"), detail.getAmount(), "明细金额=订单金额");

        ArgumentCaptor<SettlementOrder> settlementCaptor = ArgumentCaptor.forClass(SettlementOrder.class);
        verify(settlementOrderService).save(settlementCaptor.capture());
        SettlementOrder settlement = settlementCaptor.getValue();
        assertNotNull(settlement.getId(), "结算单 id 必须落库前确定");
        assertEquals("STL" + SETTLEMENT_ID, settlement.getSettlementNo(), "结算单号=STL+雪花id");
        assertEquals(ORDER_ID, settlement.getOrderId(), "结算单挂订单");
        assertEquals(SettlementOrder.DIRECTION_RECEIVABLE, settlement.getDirection(), "方向=应收");
        assertEquals(SettlementOrder.STATUS_PENDING, settlement.getStatus(), "状态=待对账");
        assertEquals(SettlementOrder.OBJECT_MEMBER, settlement.getSettleObjectType(), "结算对象=客户");
        assertEquals("3001", settlement.getSettleObjectId(), "结算对象 id=订单 memberId");
        assertEquals(new BigDecimal("128.50"), settlement.getReceivableAmount(), "应收金额=订单金额");
        assertEquals(BigDecimal.ZERO, settlement.getPayableAmount(), "应付为 0");
        assertEquals(BigDecimal.ZERO, settlement.getSettledAmount(), "已结为 0");
        assertEquals(1, settlement.getOrderCount(), "单数 1");
    }

    @Test
    @DisplayName("回单挂账未清：不落应收、不写明细与结算单（FEAT-028）")
    void receiptSuspenseBlocking_skipsSettlement() {
        when(settlementOrderService.getOne(any())).thenReturn(null);
        when(receiptSuspenseService.hasBlocking(ORDER_ID)).thenReturn(true);

        service.settle(String.valueOf(ORDER_ID), String.valueOf(TRANSPORT_ORDER_ID));

        verify(freightDetailService, never()).save(any());
        verify(settlementOrderService, never()).save(any());
        verify(orderService, never()).getById(any(java.io.Serializable.class));
    }

    @Test
    @DisplayName("重复签收：结算单已存在直接幂等返回，不写任何数据")
    void duplicateDelivery_idempotentSkip() {
        when(settlementOrderService.getOne(any())).thenReturn(new SettlementOrder());

        service.settle(String.valueOf(ORDER_ID), String.valueOf(TRANSPORT_ORDER_ID));

        verify(freightDetailService, never()).save(any());
        verify(settlementOrderService, never()).save(any());
        verify(orderService, never()).getById(any(java.io.Serializable.class));
    }

    @Test
    @DisplayName("订单 id 非法：直接跳过，不查库")
    void invalidOrderId_skipped() {
        service.settle("abc", String.valueOf(TRANSPORT_ORDER_ID));

        verify(settlementOrderService, never()).getOne(any());
        verify(freightDetailService, never()).save(any());
    }

    @Test
    @DisplayName("订单不存在：跳过，不写明细与结算单")
    void orderMissing_skipped() {
        when(settlementOrderService.getOne(any())).thenReturn(null);
        when(orderService.getById(any(java.io.Serializable.class))).thenReturn(null);

        service.settle(String.valueOf(ORDER_ID), String.valueOf(TRANSPORT_ORDER_ID));

        verify(freightDetailService, never()).save(any());
        verify(settlementOrderService, never()).save(any());
    }

    @Test
    @DisplayName("运费明细已存在：不重复插入，结算单照常生成")
    void detailExists_notDuplicated() {
        when(settlementOrderService.getOne(any())).thenReturn(null);
        when(orderService.getById(any(java.io.Serializable.class))).thenReturn(order(3001L, new BigDecimal("88.00")));
        when(freightDetailService.getOne(any())).thenReturn(new FreightDetail());
        when(idGenerator.nextId(any())).thenReturn(SETTLEMENT_ID);

        service.settle(String.valueOf(ORDER_ID), String.valueOf(TRANSPORT_ORDER_ID));

        verify(freightDetailService, never()).save(any());
        verify(settlementOrderService).save(any());
    }

    @Test
    @DisplayName("散客订单无 memberId：结算对象落 GUEST_OBJECT_ID 兜底")
    void guestOrder_usesGuestObjectId() {
        when(settlementOrderService.getOne(any())).thenReturn(null);
        when(orderService.getById(any(java.io.Serializable.class))).thenReturn(order(null, BigDecimal.ZERO));
        when(freightDetailService.getOne(any())).thenReturn(new FreightDetail());
        when(idGenerator.nextId(any())).thenReturn(SETTLEMENT_ID);

        service.settle(String.valueOf(ORDER_ID), String.valueOf(TRANSPORT_ORDER_ID));

        ArgumentCaptor<SettlementOrder> captor = ArgumentCaptor.forClass(SettlementOrder.class);
        verify(settlementOrderService).save(captor.capture());
        assertEquals(SettlementOrder.GUEST_OBJECT_ID, captor.getValue().getSettleObjectId(), "散客兜底对象 id");
        assertEquals(BigDecimal.ZERO, captor.getValue().getReceivableAmount(), "金额为空按 0");
    }

    @Test
    @DisplayName("并发撞唯一键：回查既有单后正常返回，不抛异常")
    void duplicateKey_reQueriedAndReturned() {
        SettlementOrder existed = new SettlementOrder();
        existed.setSettlementNo("STL700009");
        when(settlementOrderService.getOne(any())).thenReturn(null, existed);
        when(orderService.getById(any(java.io.Serializable.class))).thenReturn(order(3001L, new BigDecimal("66.00")));
        when(freightDetailService.getOne(any())).thenReturn(new FreightDetail());
        when(idGenerator.nextId(any())).thenReturn(SETTLEMENT_ID);
        when(settlementOrderService.save(any())).thenThrow(new DuplicateKeyException("uk_order_id"));

        service.settle(String.valueOf(ORDER_ID), String.valueOf(TRANSPORT_ORDER_ID));

        verify(settlementOrderService).save(any());
    }

    private Order order(Long memberId, BigDecimal amount) {
        Order order = new Order();
        order.setId(ORDER_ID);
        order.setMemberId(memberId);
        order.setAmount(amount);
        return order;
    }
}
