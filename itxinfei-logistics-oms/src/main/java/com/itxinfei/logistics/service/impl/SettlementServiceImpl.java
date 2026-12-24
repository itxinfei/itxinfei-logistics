package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.itxinfei.logistics.common.CustomIdGenerator;
import com.itxinfei.logistics.common.utils.IdConverter;
import com.itxinfei.logistics.entity.FreightDetail;
import com.itxinfei.logistics.entity.Order;
import com.itxinfei.logistics.entity.SettlementOrder;
import com.itxinfei.logistics.service.IFreightDetailService;
import com.itxinfei.logistics.service.IOrderService;
import com.itxinfei.logistics.service.IReceiptSuspenseService;
import com.itxinfei.logistics.service.ISettlementOrderService;
import com.itxinfei.logistics.service.SettlementService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 结算服务实现
 *
 * <p>最小可落地闭环：订单签收 → 落一条运费明细（订单总价）→ 生成应收结算单（待对账）。</p>
 *
 * <p>事务采用 REQUIRES_NEW：结算独立成事务，结算异常仅回滚结算写入，
 * 不污染签收主流程；事件/签收双触发时靠"先查后建 + 唯一索引"保证幂等。</p>
 *
 * <p>外部依赖边界（本次不实现，需外部资质）：
 * 真实微信/支付宝收款、数电票开具、银行付款，均由外部渠道网关对接，
 * 本服务只生成内部应收单据，不触达任何外部资金/税控接口。</p>
 */
@Slf4j
@Service
public class SettlementServiceImpl implements SettlementService {

    @Autowired
    private ISettlementOrderService settlementOrderService;

    @Autowired
    private IFreightDetailService freightDetailService;

    @Autowired
    private IOrderService orderService;

    @Autowired
    private CustomIdGenerator idGenerator;

    @Autowired
    private IReceiptSuspenseService receiptSuspenseService;

    /**
     * 订单签收结算
     *
     * <p>异常不外抛：结算失败只回滚本结算事务并记录日志，
     * 签收结果不受影响；但返回 false 让调用方登记待发箱补偿（B-1），
     * 后续可通过 XXL-Job 重试或人工补偿再次触发（幂等）。</p>
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public boolean settle(String orderId, String transportOrderId) {
        try {
            doSettle(orderId, transportOrderId);
            return true;
        } catch (Exception e) {
            log.error("[结算] 订单[{}]结算处理异常，回滚结算事务（不影响签收）", orderId, e);
            // 标记当前(REQUIRES_NEW)事务回滚，不向外抛出以免污染调用方事务
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
            return false;
        }
    }

    /**
     * 实际结算逻辑（幂等）
     */
    private void doSettle(String orderId, String transportOrderId) {
        Long orderIdValue = IdConverter.toLong(orderId);
        if (orderIdValue == null) {
            log.warn("[结算] 订单id为空，跳过结算");
            return;
        }
        Long transportOrderIdValue = IdConverter.toLong(transportOrderId);

        // 幂等：结算单已存在（重复交付事件/重复状态更新）直接返回
        SettlementOrder existing = settlementOrderService.getOne(
                new LambdaQueryWrapper<SettlementOrder>()
                        .eq(SettlementOrder::getOrderId, orderIdValue));
        if (existing != null) {
            log.info("[结算] 订单[{}]结算单已存在，幂等跳过: settlementNo={}", orderId, existing.getSettlementNo());
            return;
        }

        // FEAT-028：回单缺失未清（挂账 status=待补传且仍阻断）时不落应收，进挂账清单等补传/核销
        if (receiptSuspenseService.hasBlocking(orderIdValue)) {
            log.warn("[结算] 订单[{}]存在未处理回单挂账，暂不落应收；补传/核销后再次触发可恢复", orderId);
            return;
        }

        Order order = orderService.getById(orderIdValue);
        if (order == null) {
            log.warn("[结算] 订单不存在，跳过结算: orderId={}", orderId);
            return;
        }
        BigDecimal amount = order.getAmount() == null ? BigDecimal.ZERO : order.getAmount();
        LocalDateTime now = LocalDateTime.now();

        // ① 运费明细：最小闭环先按"总价 + 默认费用项(运费)"落一条
        //    后续 Drools 规则扩展后，在此按费用项拆分首重/续重/保价/上楼等多条明细
        FreightDetail existDetail = freightDetailService.getOne(
                new LambdaQueryWrapper<FreightDetail>()
                        .eq(FreightDetail::getOrderId, orderIdValue)
                        .eq(FreightDetail::getFeeItem, FreightDetail.FEE_ITEM_FREIGHT));
        if (existDetail == null) {
            FreightDetail detail = new FreightDetail();
            detail.setOrderId(orderIdValue);
            detail.setTransportOrderId(transportOrderIdValue);
            detail.setFeeItem(FreightDetail.FEE_ITEM_FREIGHT);
            detail.setFeeItemName(FreightDetail.FEE_ITEM_NAME_FREIGHT);
            detail.setQuantity(BigDecimal.ONE);
            detail.setUnit(FreightDetail.UNIT_TICKET);
            detail.setUnitPrice(amount);
            detail.setAmount(amount);
            detail.setCreateTime(now);
            // id 走 ASSIGN_ID 自动雪花
            // 并发双触发（MQ + 同步签收）由唯一键 uk_tenant_order_fee 兜底：撞键视为明细已存在，
            // 继续走结算单流程；若让异常外抛，会被 settle 外层当作结算失败整体回滚（结算单也丢失）
            try {
                freightDetailService.save(detail);
            } catch (DuplicateKeyException e) {
                log.info("[结算] 订单[{}]运费明细已存在（并发或重复触发），跳过明细写入", orderIdValue);
            }
        }

        // ② 结算单：应收客户、状态=待对账，应收金额=订单金额
        //    settlement_no 非空且需在落库前确定，用雪花id预生成并显式赋值（ASSIGN_ID 不覆盖非空id）
        Long settlementId = idGenerator.nextId(new SettlementOrder());
        SettlementOrder settlement = new SettlementOrder();
        settlement.setId(settlementId);
        settlement.setSettlementNo("STL" + settlementId);
        settlement.setOrderId(orderIdValue);
        settlement.setTransportOrderId(transportOrderIdValue);
        settlement.setSettleObjectType(SettlementOrder.OBJECT_MEMBER);
        // 散客无 memberId 时兜底，避免非空约束写入失败
        settlement.setSettleObjectId(order.getMemberId() == null
                ? SettlementOrder.GUEST_OBJECT_ID
                : String.valueOf(order.getMemberId()));
        settlement.setDirection(SettlementOrder.DIRECTION_RECEIVABLE);
        settlement.setPeriodStart(now.toLocalDate());
        settlement.setPeriodEnd(now.toLocalDate());
        settlement.setOrderCount(1);
        settlement.setReceivableAmount(amount);
        settlement.setPayableAmount(BigDecimal.ZERO);
        settlement.setSettledAmount(BigDecimal.ZERO);
        settlement.setStatus(SettlementOrder.STATUS_PENDING);
        settlement.setCreateTime(now);
        settlement.setUpdateTime(now);
        try {
            settlementOrderService.save(settlement);
        } catch (DuplicateKeyException e) {
            // 并发窗口：两个线程同时通过上方 check-then-insert 检查后，后到者撞 uk_order_id。
            // 这是幂等兜底路径而非错误——回查既有单直接返回，不记 error、不外抛。
            SettlementOrder existed = settlementOrderService.getOne(
                    new LambdaQueryWrapper<SettlementOrder>()
                            .eq(SettlementOrder::getOrderId, orderIdValue));
            log.info("[结算] 订单[{}]结算单已由并发请求生成，幂等返回: settlementNo={}",
                    orderId, existed == null ? "unknown" : existed.getSettlementNo());
            return;
        }

        log.info("[结算] 订单[{}]结算单已生成: settlementNo={}, 应收金额={}",
                orderId, settlement.getSettlementNo(), amount);
    }
}
