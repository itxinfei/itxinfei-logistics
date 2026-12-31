package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.common.CustomIdGenerator;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.entity.CarrierPayable;
import com.itxinfei.logistics.entity.FreightBill;
import com.itxinfei.logistics.entity.ExportLog;
import com.itxinfei.logistics.entity.FreightBillDiffReason;
import com.itxinfei.logistics.entity.OmsExceptionClaim;
import com.itxinfei.logistics.entity.OrderFee;
import com.itxinfei.logistics.entity.SettlementOrder;
import com.itxinfei.logistics.mapper.FreightBillMapper;
import com.itxinfei.logistics.service.ICarrierPayableService;
import com.itxinfei.logistics.service.IExceptionClaimService;
import com.itxinfei.logistics.service.IFreightBillService;
import com.itxinfei.logistics.service.IOrderFeeService;
import com.itxinfei.logistics.service.ISettlementOrderService;
import com.itxinfei.logistics.common.utils.PageQuery;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 客户运费账单 Service 实现（P0-6b 应收对账闭环，据《21》§1.5）
 *
 * <p>核心不变量：账单是归集视图，明细即 {@link SettlementOrder}（不建明细表、不双写金额）；
 * 金额只读结算单 receivable_amount 汇总，调账一律走调整记录，禁止 UPDATE 原金额。</p>
 */
@Slf4j
@Service
public class FreightBillServiceImpl extends ServiceImpl<FreightBillMapper, FreightBill>
        implements IFreightBillService {

    @Autowired
    private ISettlementOrderService settlementOrderService;

    @Autowired
    private ICarrierPayableService carrierPayableService;

    @Autowired
    private IExceptionClaimService exceptionClaimService;

    @Autowired
    private IOrderFeeService orderFeeService;

    @Autowired
    private com.itxinfei.logistics.mapper.ExportLogMapper exportLogMapper;

    /**
     * 自身代理：批量出账需逐个调用带 {@code @Transactional} 的 {@link #generate}，
     * 类内自调用会绕过 Spring 代理导致事务失效（出现「账单已落库但结算单未回写」的中间态），
     * 故注入自身代理；{@code @Lazy} 断开构造期循环依赖。
     */
    @Autowired
    @org.springframework.context.annotation.Lazy
    private IFreightBillService self;

    @Autowired
    private CustomIdGenerator idGenerator;

    /** FEAT-003：订单快照只读查询（用于账单详情展示各订单计价依据） */
    @Autowired
    private com.itxinfei.logistics.mapper.OrderMapper orderMapper;
    /** 毛利差额率告警阈值（默认 2%，可用 finance.reconcile.diff-threshold 覆盖） */
    @Value("${finance.reconcile.diff-threshold:0.02}")
    private BigDecimal diffThreshold;

    /** 账单信用账期天数（到期日 = 账期结束 + 该值，默认 30，可用 finance.bill.due-days 覆盖） */
    @Value("${finance.bill.due-days:30}")
    private int billDueDays;

    /** 理赔"已赔付"状态（真源在 StateTransitionValidator#validateExceptionClaimTransition） */
    private static final int CLAIM_STATUS_COMPENSATED = 3;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public FreightBill generate(String customerId, LocalDate periodStart, LocalDate periodEnd, Long operatorId) {
        return generate(customerId, periodStart, periodEnd, operatorId, null);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public FreightBill generate(String customerId, LocalDate periodStart, LocalDate periodEnd, Long operatorId,
                                String counterparty) {
        if (customerId == null || customerId.isBlank() || periodStart == null || periodEnd == null) {
            throw new IllegalArgumentException("客户id与账期起止不能为空");
        }
        if (periodEnd.isBefore(periodStart)) {
            throw new IllegalArgumentException("账期起止不合法（结束早于开始）");
        }

        // ① 前置闸口：同客户同账期已有锁定账单（已关账）则拒绝重新出账，避免绕过锁定口径
        Long lockedCount = baseMapper.selectCount(new LambdaQueryWrapper<FreightBill>()
                .eq(FreightBill::getCustomerId, customerId)
                .eq(FreightBill::getPeriodStart, periodStart)
                .eq(FreightBill::getPeriodEnd, periodEnd)
                .eq(FreightBill::getLockStatus, FreightBill.LOCK_STATUS_LOCKED));
        if (lockedCount != null && lockedCount > 0) {
            log.warn("[账单] 同客户同账期存在已锁定账单，拒绝生成: customerId={}, period={}~{}",
                    customerId, periodStart, periodEnd);
            throw new XfException("该客户该账期账单已锁定（已关账），如需调整请先反锁", 400);
        }

        // ① 幂等：同客户同账期已有未核销/未作废账单则拒绝（不重复归集）
        //    已作废(3)不算占用：作废时结算单已释放，允许重新生成；争议中(4)仍占用，避免同一批单重复出账
        Long existCount = baseMapper.selectCount(new LambdaQueryWrapper<FreightBill>()
                .eq(FreightBill::getCustomerId, customerId)
                .eq(FreightBill::getPeriodStart, periodStart)
                .eq(FreightBill::getPeriodEnd, periodEnd)
                .notIn(FreightBill::getStatus, FreightBill.STATUS_WRITTEN_OFF, FreightBill.STATUS_VOIDED));
        if (existCount != null && existCount > 0) {
            log.warn("[账单] 同客户同账期已存在未核销账单，拒绝重复生成: customerId={}, period={}~{}",
                    customerId, periodStart, periodEnd);
            return null;
        }

        // ② 归集：该客户 应收 且 status∈{待对账,已对账} 且未归账(bill_id 为空) 且签收日落在账期内的结算单
        List<SettlementOrder> settlements = listSettleableSettlements(customerId, periodStart, periodEnd);
        if (settlements.isEmpty()) {
            log.warn("[账单] 账期内无可归集的应收结算单: customerId={}, period={}~{}", customerId, periodStart, periodEnd);
            return null;
        }

        // ③ 落账单（雪花id预生成，bill_no 落库前确定）
        Long billId = idGenerator.nextId(new FreightBill());
        BigDecimal freight = settlements.stream()
                .map(s -> s.getReceivableAmount() == null ? BigDecimal.ZERO : s.getReceivableAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        // FEAT-014：附加费按 oms_order_fee 归集三类（PICKUP/DELIVERY/其余），与基础运费合成总额。
        // 口径：freight=Σ结算单应收；附加费=出账时点快照，落库后固化，不随后续补录变动。
        Map<String, BigDecimal> feeSum = sumOrderFees(settlements);
        BigDecimal pickup = nullToZero(feeSum.get(FreightBill.ITEM_PICKUP));
        BigDecimal delivery = nullToZero(feeSum.get(FreightBill.ITEM_DELIVERY));
        BigDecimal valueAdded = nullToZero(feeSum.get(VALUE_ADDED_KEY));
        BigDecimal total = freight.add(pickup).add(delivery).add(valueAdded);

        LocalDateTime now = LocalDateTime.now();
        FreightBill bill = new FreightBill();
        bill.setId(billId);
        bill.setBillNo("FB" + billId);
        bill.setBillType(FreightBill.BILL_TYPE_RECEIVABLE);
        bill.setCustomerId(customerId);
        // 对手方名称由 BFF 带入；缺失时回落 customer_id，不臆造名称
        bill.setCounterparty(StringUtils.isBlank(counterparty) ? customerId : StringUtils.left(counterparty, 128));
        bill.setPeriodStart(periodStart);
        bill.setPeriodEnd(periodEnd);
        bill.setDueDate(periodEnd.plusDays(Math.max(0, billDueDays)));
        bill.setOrderCount(settlements.size());
        bill.setFreightAmount(freight);
        bill.setPickupAmount(pickup);
        bill.setDeliveryAmount(delivery);
        bill.setValueAddedAmount(valueAdded);
        bill.setTotalAmount(total);
        bill.setStatus(FreightBill.STATUS_PENDING);
        bill.setCreateBy(operatorId);
        bill.setCreateTime(now);
        bill.setUpdateBy(operatorId);
        bill.setUpdateTime(now);
        try {
            baseMapper.insert(bill);
        } catch (DuplicateKeyException e) {
            // 并发下另一笔生成抢先落库：唯一索引 uk_tenant_active_period 兜住，按幂等拒绝
            log.warn("[账单] 并发重复生成被唯一索引拦下: customerId={}, period={}~{}",
                    customerId, periodStart, periodEnd);
            return null;
        }

        // ④ 回写结算单 bill_id（只回写本次归集的、仍为待对账/已对账且未归账的，避免覆盖他人并发归集）
        writeBackBillIds(settlements, billId, now);
        log.info("[账单] 生成成功: billNo={}, customerId={}, 归集结算单={} 笔, 应收总额={}",
                bill.getBillNo(), customerId, settlements.size(), total);
        return bill;
    }

    /**
     * 按账期批量出账（自动化月结）。
     *
     * <p>口径守恒：客户清单＝账期内「有可归集应收结算单」的 settle_object_id 去重，
     * 出账动作一律走 {@link #generate}（自身代理调用，事务与幂等语义不变），
     * 本方法<b>不加</b>事务——单个客户失败不回滚其余客户，结果逐条留痕返回。</p>
     */
    @Override
    public Map<String, Object> generateByPeriod(String periodStart, String periodEnd, Long operatorId) {
        LocalDate start = LocalDate.parse(periodStart);
        LocalDate end = LocalDate.parse(periodEnd);
        if (end.isBefore(start)) {
            throw new IllegalArgumentException("账期起止不合法（结束早于开始）");
        }
        long op = operatorId == null ? 0L : operatorId;

        List<String> customerIds = listSettleableCustomerIds(start, end);

        int generated = 0;
        int skipped = 0;
        int failed = 0;
        List<String> billNos = new ArrayList<>();
        List<Map<String, Object>> failures = new ArrayList<>();
        for (String customerId : customerIds) {
            try {
                FreightBill bill = self.generate(customerId, start, end, op, null);
                if (bill == null) {
                    // 同客户同账期已有未核销账单（幂等）或无可归集结算单
                    skipped++;
                    continue;
                }
                generated++;
                billNos.add(bill.getBillNo());
            } catch (XfException e) {
                // 已锁定（已关账）等业务拒绝：计跳过，不视为故障
                skipped++;
                log.warn("[月结] 客户{}跳过: {}", customerId, e.getMessage());
            } catch (Exception e) {
                failed++;
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("customerId", customerId);
                item.put("reason", e.getMessage());
                failures.add(item);
                log.error("[月结] 客户{}出账失败", customerId, e);
            }
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("periodStart", periodStart);
        summary.put("periodEnd", periodEnd);
        summary.put("scanned", customerIds.size());
        summary.put("generated", generated);
        summary.put("skipped", skipped);
        summary.put("failed", failed);
        summary.put("billNos", billNos);
        summary.put("failures", failures);
        log.info("[月结] 应收批量出账完成: period={}~, 扫描={}, 生成={}, 跳过={}, 失败={}",
                periodStart, periodEnd, customerIds.size(), generated, skipped, failed);
        return summary;
    }

    /**
     * 账期内「有可归集应收结算单」的客户 id（去重排序）。
     *
     * <p>抽为独立 protected 方法便于单测覆写（生产语义＝generate 的归集条件：
     * direction=应收、status∈{待对账,已对账}、bill_id 为空、period_start 落账期）。</p>
     */
    protected List<String> listSettleableCustomerIds(LocalDate start, LocalDate end) {
        List<SettlementOrder> settleable = settlementOrderService.lambdaQuery()
                .eq(SettlementOrder::getDirection, SettlementOrder.DIRECTION_RECEIVABLE)
                .in(SettlementOrder::getStatus, SettlementOrder.STATUS_PENDING, SettlementOrder.STATUS_RECONCILED)
                .isNull(SettlementOrder::getBillId)
                .ge(SettlementOrder::getPeriodStart, start)
                .le(SettlementOrder::getPeriodStart, end)
                .list();
        return settleable.stream()
                .map(SettlementOrder::getSettleObjectId)
                .filter(StringUtils::isNotBlank)
                .distinct()
                .sorted()
                .toList();
    }

    /**
     * 归集可出账的结算单（抽为独立方法便于单测覆写；生产语义见调用处注释）。
     */
    protected List<SettlementOrder> listSettleableSettlements(String customerId, LocalDate periodStart,
                                                             LocalDate periodEnd) {
        return settlementOrderService.lambdaQuery()
                .eq(SettlementOrder::getSettleObjectId, customerId)
                .eq(SettlementOrder::getDirection, SettlementOrder.DIRECTION_RECEIVABLE)
                .in(SettlementOrder::getStatus, SettlementOrder.STATUS_PENDING, SettlementOrder.STATUS_RECONCILED)
                .isNull(SettlementOrder::getBillId)
                .ge(SettlementOrder::getPeriodStart, periodStart)
                .le(SettlementOrder::getPeriodStart, periodEnd)
                .list();
    }

    /**
     * 回写结算单 bill_id（条件更新，未命中只告警不抛——可能已被并发归集）。
     */
    protected void writeBackBillIds(List<SettlementOrder> settlements, Long billId, LocalDateTime now) {
        for (SettlementOrder s : settlements) {
            SettlementOrder upd = new SettlementOrder();
            upd.setId(s.getId());
            upd.setBillId(billId);
            upd.setUpdateTime(now);
            boolean ok = settlementOrderService.lambdaUpdate()
                    .eq(SettlementOrder::getId, s.getId())
                    .isNull(SettlementOrder::getBillId)
                    .update(upd);
            if (!ok) {
                log.warn("[账单] 结算单 bill_id 回写未命中(可能已被并发归集): settlementId={}", s.getId());
            }
        }
    }

    @Override
    public Map<String, Object> reconcile(Long billId) {
        FreightBill bill = baseMapper.selectById(billId);
        if (bill == null) {
            return null;
        }
        List<SettlementOrder> settlements = listSettlements(billId);
        BigDecimal sum = settlements.stream()
                .map(s -> s.getReceivableAmount() == null ? BigDecimal.ZERO : s.getReceivableAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        // FEAT-014 分项口径：账单快照四类（freight 来自结算单汇总，三类附加来自 oms_order_fee）
        BigDecimal pickup = nullToZero(bill.getPickupAmount());
        BigDecimal delivery = nullToZero(bill.getDeliveryAmount());
        BigDecimal valueAdded = nullToZero(bill.getValueAddedAmount());

        // 附加费实时重算：与账单快照不同说明"出账后又有补录/调整"，需人工确认差异原因
        BigDecimal surchargeNow = currentSurcharge(settlements);
        BigDecimal surchargeSnapshot = pickup.add(delivery).add(valueAdded);
        boolean surchargeChanged = surchargeNow.compareTo(surchargeSnapshot) != 0;

        // 差异标记：账单应收 vs Σ(结算单应收 + 当前附加费)。
        // 恒为 0 表示账单与单据一致；非 0 只展示不自动改，需人工标记差异原因（FEAT-014 验收②）。
        // 与 confirm() 落库口径共用 computeDiff()，避免出现两套差异算法。
        BigDecimal diff = computeDiff(bill, settlements);

        Map<String, Object> vo = new HashMap<>();
        vo.put("bill", bill);
        vo.put("settlements", settlements);
        vo.put("sumReceivable", sum);
        vo.put("freightAmount", nullToZero(bill.getFreightAmount()));
        vo.put("pickupAmount", pickup);
        vo.put("deliveryAmount", delivery);
        vo.put("valueAddedAmount", valueAdded);
        vo.put("surchargeSnapshot", surchargeSnapshot);
        vo.put("surchargeCurrent", surchargeNow);
        vo.put("surchargeChanged", surchargeChanged);
        vo.put("diff", diff);

        // 卡 B ⑤（《79》EXC-01 与结算勾稽）：赔付抵扣列——**只读展示**。
        // 口径：本账单归集的结算单对应订单里，已赔付(COMPENSATED)理赔的赔付金额按订单累加；
        // 不参与结算单金额、不参与上方 diff（账单 vs Σ结算单）计算，金额调整口径随 C4 批次另定。
        Map<String, BigDecimal> claimDeductByOrder = new HashMap<>();
        BigDecimal claimDeductTotal = BigDecimal.ZERO;
        Set<Long> orderIds = settlements.stream()
                .map(SettlementOrder::getOrderId)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (!orderIds.isEmpty()) {
            List<OmsExceptionClaim> claims = listCompensatedClaims(orderIds);
            for (OmsExceptionClaim claim : claims) {
                BigDecimal amount = claim.getCompensateAmount() == null
                        ? BigDecimal.ZERO : claim.getCompensateAmount();
                claimDeductByOrder.merge(String.valueOf(claim.getOrderId()), amount, BigDecimal::add);
                claimDeductTotal = claimDeductTotal.add(amount);
            }
        }
        vo.put("claimDeductByOrder", claimDeductByOrder);
        vo.put("claimDeductTotal", claimDeductTotal);

        // FEAT-003：账单详情展示各订单的计价依据（协议价/规则价）与规则版本，便于对账追溯
        List<Map<String, Object>> priceSources = new java.util.ArrayList<>();
        if (!orderIds.isEmpty()) {
            for (com.itxinfei.logistics.entity.Order order : orderMapper.selectByIds(orderIds)) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("orderId", order.getId());
                item.put("orderNo", order.getOrderNo());
                item.put("amount", order.getAmount());
                item.put("priceBasis", order.getPriceBasis());
                item.put("hitAgreementId", order.getHitAgreementId());
                item.put("ruleVersion", order.getRuleVersion());
                item.put("fallbackReason", order.getFallbackReason());
                priceSources.add(item);
            }
        }
        vo.put("priceSources", priceSources);
        return vo;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean confirm(Long billId, Long operatorId) {
        FreightBill bill = baseMapper.selectById(billId);
        if (bill == null || bill.getStatus() == null || bill.getStatus() != FreightBill.STATUS_PENDING) {
            log.warn("[账单] 确认失败：账单不存在或状态非待确认: billId={}, status={}", billId, bill == null ? null : bill.getStatus());
            return false;
        }
        assertNotLocked(bill);
        LocalDateTime now = LocalDateTime.now();
        // 对账结论快照：确认即视为完成对账，落差异额与差异标记（度量基线数据源）。
        // 差异口径与 reconcile() 共用 computeDiff()；历史账单无此快照，聚合按未采集处理。
        BigDecimal diff = computeDiff(bill, listSettlements(billId));
        FreightBill upd = new FreightBill();
        upd.setId(billId);
        upd.setStatus(FreightBill.STATUS_CONFIRMED);
        upd.setConfirmTime(now);
        upd.setReconcileTime(now);
        upd.setDiffAmount(diff);
        upd.setDiffFlag(diff.compareTo(BigDecimal.ZERO) != 0 ? 1 : 0);
        upd.setUpdateBy(operatorId);
        upd.setUpdateTime(now);
        if (baseMapper.updateById(upd) == 0) {
            log.warn("[账单] 确认失败：状态写入未生效（并发冲突或账单已被变更）: billId={}", billId);
            return false;
        }

        // 联动：其下 待对账(0) 结算单 → 已对账(1)
        settlementOrderService.lambdaUpdate()
                .eq(SettlementOrder::getBillId, billId)
                .eq(SettlementOrder::getStatus, SettlementOrder.STATUS_PENDING)
                .set(SettlementOrder::getStatus, SettlementOrder.STATUS_RECONCILED)
                .set(SettlementOrder::getUpdateTime, now)
                .update();
        log.info("[账单] 确认成功: billId={} (0→1，结算单联动 0→1)", billId);
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean writeOff(Long billId, Long operatorId) {
        FreightBill bill = baseMapper.selectById(billId);
        if (bill == null || bill.getStatus() == null || bill.getStatus() != FreightBill.STATUS_CONFIRMED) {
            log.warn("[账单] 核销失败：账单不存在或状态非已确认: billId={}, status={}", billId, bill == null ? null : bill.getStatus());
            return false;
        }
        assertNotLocked(bill);
        LocalDateTime now = LocalDateTime.now();
        FreightBill upd = new FreightBill();
        upd.setId(billId);
        upd.setStatus(FreightBill.STATUS_WRITTEN_OFF);
        upd.setUpdateBy(operatorId);
        upd.setUpdateTime(now);
        if (baseMapper.updateById(upd) == 0) {
            log.warn("[账单] 核销失败：状态写入未生效（并发冲突或账单已被变更）: billId={}", billId);
            return false;
        }

        // 联动：其下 已对账(1) 结算单 → 已结算(2)
        settlementOrderService.lambdaUpdate()
                .eq(SettlementOrder::getBillId, billId)
                .eq(SettlementOrder::getStatus, SettlementOrder.STATUS_RECONCILED)
                .set(SettlementOrder::getStatus, SettlementOrder.STATUS_SETTLED)
                .set(SettlementOrder::getUpdateTime, now)
                .update();
        log.info("[账单] 核销成功: billId={} (1→2，结算单联动 1→2)", billId);
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean voidBill(Long billId, Long operatorId, String reason) {
        if (StringUtils.isBlank(reason)) {
            log.warn("[账单] 作废失败：作废原因必填: billId={}", billId);
            return false;
        }
        FreightBill bill = baseMapper.selectById(billId);
        if (bill == null || bill.getStatus() == null) {
            log.warn("[账单] 作废失败：账单不存在: billId={}", billId);
            return false;
        }
        int status = bill.getStatus();
        if (status != FreightBill.STATUS_PENDING && status != FreightBill.STATUS_CONFIRMED) {
            log.warn("[账单] 作废失败：仅待确认/已确认可作废: billId={}, status={}", billId, status);
            return false;
        }
        assertNotLocked(bill);

        LocalDateTime now = LocalDateTime.now();
        FreightBill upd = new FreightBill();
        upd.setId(billId);
        upd.setStatus(FreightBill.STATUS_VOIDED);
        upd.setVoidBy(operatorId);
        upd.setVoidTime(now);
        upd.setVoidReason(StringUtils.left(reason, 200));
        upd.setUpdateBy(operatorId);
        upd.setUpdateTime(now);
        if (baseMapper.updateById(upd) == 0) {
            log.warn("[账单] 作废失败：状态写入未生效（并发冲突或账单已被变更）: billId={}", billId);
            return false;
        }

        // 释放其下结算单：bill_id 置空 + 状态回待对账，否则这批单永远挂在作废账单下无法重新归集
        boolean released = settlementOrderService.lambdaUpdate()
                .eq(SettlementOrder::getBillId, billId)
                .in(SettlementOrder::getStatus, SettlementOrder.STATUS_PENDING, SettlementOrder.STATUS_RECONCILED)
                .set(SettlementOrder::getBillId, null)
                .set(SettlementOrder::getStatus, SettlementOrder.STATUS_PENDING)
                .set(SettlementOrder::getUpdateTime, now)
                .update();
        log.info("[账单] 作废成功: billNo={}, operator={}, reason={}, 释放结算单={}",
                bill.getBillNo(), operatorId, reason, released);
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean dispute(Long billId, Long operatorId, String reason) {
        if (StringUtils.isBlank(reason)) {
            log.warn("[账单] 转争议失败：争议原因必填: billId={}", billId);
            return false;
        }
        FreightBill bill = baseMapper.selectById(billId);
        if (bill == null || bill.getStatus() == null) {
            log.warn("[账单] 转争议失败：账单不存在: billId={}", billId);
            return false;
        }
        int status = bill.getStatus();
        if (status != FreightBill.STATUS_PENDING && status != FreightBill.STATUS_CONFIRMED) {
            log.warn("[账单] 转争议失败：仅待确认/已确认可转争议: billId={}, status={}", billId, status);
            return false;
        }
        assertNotLocked(bill);

        LocalDateTime now = LocalDateTime.now();
        FreightBill upd = new FreightBill();
        upd.setId(billId);
        upd.setStatus(FreightBill.STATUS_DISPUTED);
        upd.setDisputeReason(StringUtils.left(reason, 200));
        upd.setUpdateBy(operatorId);
        upd.setUpdateTime(now);
        if (baseMapper.updateById(upd) == 0) {
            log.warn("[账单] 转争议失败：状态写入未生效（并发冲突或账单已被变更）: billId={}", billId);
            return false;
        }
        log.info("[账单] 转争议成功: billNo={}, operator={}, reason={}", bill.getBillNo(), operatorId, reason);
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean resolveDispute(Long billId, Long operatorId) {
        FreightBill bill = baseMapper.selectById(billId);
        if (bill == null || bill.getStatus() == null || bill.getStatus() != FreightBill.STATUS_DISPUTED) {
            log.warn("[账单] 解除争议失败：账单不存在或非争议中: billId={}, status={}",
                    billId, bill == null ? null : bill.getStatus());
            return false;
        }
        assertNotLocked(bill);
        LocalDateTime now = LocalDateTime.now();
        // 回到已确认（可继续核销），清空争议原因。
        // 必须用条件更新链显式 set(dispute_reason, null)：updateById 走 NOT_NULL 策略，
        // null 字段不进 UPDATE，争议原因会残留，与「清空争议原因」的意图不符。
        // 带 status=DISPUTED 条件，并发下被抢先变更时 update 返回 0，不会误覆盖。
        boolean updated = lambdaUpdate()
                .eq(FreightBill::getId, billId)
                .eq(FreightBill::getStatus, FreightBill.STATUS_DISPUTED)
                .set(FreightBill::getStatus, FreightBill.STATUS_CONFIRMED)
                .set(FreightBill::getDisputeReason, null)
                .set(FreightBill::getUpdateBy, operatorId)
                .set(FreightBill::getUpdateTime, now)
                .update();
        if (!updated) {
            log.warn("[账单] 解除争议失败：状态写入未生效（并发冲突或账单已被变更）: billId={}", billId);
            return false;
        }
        log.info("[账单] 解除争议成功: billNo={}, operator={} (4→1)", bill.getBillNo(), operatorId);
        return true;
    }

    /**
     * 月结闸口：锁定态账单禁止任何改变金额或推进状态的写动作（《139》m3=freeze_all）。
     * 例外是反锁本身（{@link #unlock}）与只读查询。
     */
    private void assertNotLocked(FreightBill bill) {
        if (bill.getLockStatus() != null && bill.getLockStatus() == FreightBill.LOCK_STATUS_LOCKED) {
            log.warn("[账单] 账单已锁定，写动作被拒: billNo={}, billId={}", bill.getBillNo(), bill.getId());
            throw new XfException("账单已锁定，请先反锁", 400);
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void lock(Long billId, Long operatorId) {
        FreightBill bill = baseMapper.selectById(billId);
        if (bill == null) {
            log.warn("[账单] 锁定失败：账单不存在: billId={}", billId);
            throw new XfException("账单不存在", 404);
        }
        if (bill.getStatus() == null || bill.getStatus() != FreightBill.STATUS_CONFIRMED) {
            log.warn("[账单] 锁定失败：仅已确认账单可锁定: billId={}, status={}", billId, bill.getStatus());
            throw new XfException("仅已确认账单可锁定", 400);
        }
        LocalDateTime now = LocalDateTime.now();
        boolean updated = lockByCas(billId, operatorId, now);
        if (!updated) {
            log.warn("[账单] 锁定失败：CAS 未命中（并发或已锁定）: billId={}, lockStatus={}",
                    billId, bill.getLockStatus());
            throw new XfException("账单状态已变更，请刷新重试", 409);
        }
        log.info("[账单] 月结锁定成功: billNo={}, operator={}", bill.getBillNo(), operatorId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void unlock(Long billId, String reason, Long operatorId) {
        if (StringUtils.isBlank(reason)) {
            throw new XfException("反锁原因必填", 400);
        }
        FreightBill bill = baseMapper.selectById(billId);
        if (bill == null) {
            log.warn("[账单] 反锁失败：账单不存在: billId={}", billId);
            throw new XfException("账单不存在", 404);
        }
        if (bill.getLockStatus() == null || bill.getLockStatus() != FreightBill.LOCK_STATUS_LOCKED) {
            log.warn("[账单] 反锁失败：账单未锁定: billId={}, lockStatus={}", billId, bill.getLockStatus());
            throw new XfException("账单未锁定，无需反锁", 400);
        }
        LocalDateTime now = LocalDateTime.now();
        boolean updated = unlockByCas(billId, reason, operatorId, now);
        if (!updated) {
            log.warn("[账单] 反锁失败：CAS 未命中（并发或已反锁）: billId={}", billId);
            throw new XfException("账单状态已变更，请刷新重试", 409);
        }
        log.info("[账单] 反锁成功: billNo={}, operator={}, reason={}", bill.getBillNo(), operatorId,
                StringUtils.left(reason, 50));
    }

    /**
     * 锁定 CAS 落库（抽为独立方法便于单测覆写；生产语义见 {@link #lock}）。
     * 条件带 lock_status=未锁定，并发下只可能一方成功。
     */
    protected boolean lockByCas(Long billId, Long operatorId, LocalDateTime now) {
        return lambdaUpdate()
                .eq(FreightBill::getId, billId)
                .eq(FreightBill::getLockStatus, FreightBill.LOCK_STATUS_UNLOCKED)
                .set(FreightBill::getLockStatus, FreightBill.LOCK_STATUS_LOCKED)
                .set(FreightBill::getLockBy, operatorId)
                .set(FreightBill::getLockTime, now)
                .set(FreightBill::getUpdateBy, operatorId)
                .set(FreightBill::getUpdateTime, now)
                .update();
    }

    /**
     * 反锁 CAS 落库（抽为独立方法便于单测覆写；生产语义见 {@link #unlock}）。
     * 原因留痕（截断 200），操作人/时间随更新写入。
     */
    protected boolean unlockByCas(Long billId, String reason, Long operatorId, LocalDateTime now) {
        return lambdaUpdate()
                .eq(FreightBill::getId, billId)
                .eq(FreightBill::getLockStatus, FreightBill.LOCK_STATUS_LOCKED)
                .set(FreightBill::getLockStatus, FreightBill.LOCK_STATUS_UNLOCKED)
                .set(FreightBill::getUnlockBy, operatorId)
                .set(FreightBill::getUnlockTime, now)
                .set(FreightBill::getUnlockReason, StringUtils.left(reason, 200))
                .set(FreightBill::getUpdateBy, operatorId)
                .set(FreightBill::getUpdateTime, now)
                .update();
    }

    @Override
    public List<SettlementOrder> listSettlements(Long billId) {
        return settlementOrderService.lambdaQuery()
                .eq(SettlementOrder::getBillId, billId)
                .orderByDesc(SettlementOrder::getCreateTime)
                .list();
    }

    /** 增值/其他附加费的归集键（非 PICKUP、非 DELIVERY 的 fee_code 全部并入） */
    private static final String VALUE_ADDED_KEY = "VALUE_ADDED";

    /** 对账单导出列白名单（FEAT-014；与前端/CSV 表头一致，改列须同步导出留痕快照） */
    private static final List<String> STATEMENT_EXPORT_COLUMNS = List.of(
            "行类型", "账单号", "结算单号", "订单id", "账期起", "账期止",
            "基础运费(元)", "取件费(元)", "派送费(元)", "增值/其他(元)", "应收合计(元)",
            "状态", "差异(元)", "差异原因", "差异说明");

    /** 账单状态文案（对外导出用，与前端标签一致） */
    private static final Map<Integer, String> BILL_STATUS_LABELS = Map.of(
            FreightBill.STATUS_PENDING, "待确认",
            FreightBill.STATUS_CONFIRMED, "已确认",
            FreightBill.STATUS_WRITTEN_OFF, "已核销",
            FreightBill.STATUS_VOIDED, "已作废",
            FreightBill.STATUS_DISPUTED, "争议中");

    @Override
    public List<Map<String, Object>> exportRows(Long billId, Long operatorId) {
        FreightBill bill = baseMapper.selectById(billId);
        if (bill == null) {
            log.warn("[对账单] 导出失败：账单不存在: billId={}", billId);
            return null;
        }
        List<SettlementOrder> settlements = listSettlements(billId);

        BigDecimal freight = nullToZero(bill.getFreightAmount());
        BigDecimal pickup = nullToZero(bill.getPickupAmount());
        BigDecimal delivery = nullToZero(bill.getDeliveryAmount());
        BigDecimal valueAdded = nullToZero(bill.getValueAddedAmount());
        BigDecimal surcharge = pickup.add(delivery).add(valueAdded);
        // 差异 = 账单总额 − Σ(结算单应收 + 当前附加费)；非 0 说明出账后附加费有变动
        Map<String, BigDecimal> feeSum = sumOrderFees(settlements);
        BigDecimal surchargeNow = nullToZero(feeSum.get(FreightBill.ITEM_PICKUP))
                .add(nullToZero(feeSum.get(FreightBill.ITEM_DELIVERY)))
                .add(nullToZero(feeSum.get(VALUE_ADDED_KEY)));
        BigDecimal sumReceivable = settlements.stream()
                .map(s -> s.getReceivableAmount() == null ? BigDecimal.ZERO : s.getReceivableAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal diff = nullToZero(bill.getTotalAmount()).subtract(sumReceivable).subtract(surchargeNow);
        boolean hasDiff = diff.compareTo(BigDecimal.ZERO) != 0 || surcharge.compareTo(surchargeNow) != 0;

        List<Map<String, Object>> rows = new java.util.ArrayList<>();
        // ① 账单头行：承载分项、总额、状态与差异标记（差异原因人工标记后随导出下发）
        Map<String, Object> head = new java.util.LinkedHashMap<>();
        head.put("行类型", "账单头");
        head.put("账单号", bill.getBillNo() == null ? "" : bill.getBillNo());
        head.put("结算单号", "");
        head.put("订单id", "");
        head.put("账期起", bill.getPeriodStart() == null ? "" : bill.getPeriodStart().toString());
        head.put("账期止", bill.getPeriodEnd() == null ? "" : bill.getPeriodEnd().toString());
        head.put("基础运费(元)", freight.toPlainString());
        head.put("取件费(元)", pickup.toPlainString());
        head.put("派送费(元)", delivery.toPlainString());
        head.put("增值/其他(元)", valueAdded.toPlainString());
        head.put("应收合计(元)", nullToZero(bill.getTotalAmount()).toPlainString());
        head.put("状态", BILL_STATUS_LABELS.getOrDefault(
                bill.getStatus() == null ? -1 : bill.getStatus(), String.valueOf(bill.getStatus())));
        head.put("差异(元)", hasDiff ? diff.toPlainString() : "0.00");
        head.put("差异原因", hasDiff ? Objects.toString(bill.getDiffReason(), "") : "");
        head.put("差异说明", hasDiff ? Objects.toString(bill.getDiffNote(), "") : "");
        rows.add(head);

        // ② 明细行：每张结算单一笔应收；差异属性随账单头（行级无独立口径，不伪造行级差异）
        for (SettlementOrder s : settlements) {
            Map<String, Object> row = new java.util.LinkedHashMap<>();
            row.put("行类型", "结算单");
            row.put("账单号", bill.getBillNo() == null ? "" : bill.getBillNo());
            row.put("结算单号", s.getSettlementNo() == null ? "" : s.getSettlementNo());
            row.put("订单id", s.getOrderId() == null ? "" : String.valueOf(s.getOrderId()));
            row.put("账期起", s.getPeriodStart() == null ? "" : s.getPeriodStart().toString());
            row.put("账期止", s.getPeriodEnd() == null ? "" : s.getPeriodEnd().toString());
            row.put("基础运费(元)", nullToZero(s.getReceivableAmount()).toPlainString());
            row.put("取件费(元)", "");
            row.put("派送费(元)", "");
            row.put("增值/其他(元)", "");
            row.put("应收合计(元)", nullToZero(s.getReceivableAmount()).toPlainString());
            row.put("状态", "");
            row.put("差异(元)", hasDiff ? diff.toPlainString() : "0.00");
            row.put("差异原因", hasDiff ? Objects.toString(bill.getDiffReason(), "") : "");
            row.put("差异说明", hasDiff ? Objects.toString(bill.getDiffNote(), "") : "");
            rows.add(row);
        }

        // ③ 导出留痕：谁、何时、什么条件、哪几列、多少行
        Long logId = idGenerator.nextId(new ExportLog());
        ExportLog exportLog = new ExportLog();
        exportLog.setId(logId);
        exportLog.setExportNo("EX" + logId);
        exportLog.setBizType(ExportLog.BIZ_FREIGHT_BILL_STATEMENT);
        exportLog.setQueryParams(StringUtils.left("billId=" + billId + "&billNo=" + bill.getBillNo(), 500));
        exportLog.setColumnWhitelist(StringUtils.left(String.join(",", STATEMENT_EXPORT_COLUMNS), 500));
        exportLog.setRowCount(rows.size());
        exportLog.setOperatorId(operatorId);
        exportLog.setCreateTime(LocalDateTime.now());
        exportLogMapper.insert(exportLog);
        log.info("[对账单] 导出完成: billNo={}, 行数={}, 操作人={}, 留痕号={}",
                bill.getBillNo(), rows.size(), operatorId, exportLog.getExportNo());
        return rows;
    }

    /**
     * 按费用项编码归集订单附加费（FEAT-014）。
     *
     * <p>PICKUP → 取件费；DELIVERY → 派送费；其余 fee_code（燃油/超重/等待/过路/装卸/空返…）→ 增值/其他。
     * 数据源唯一：{@code oms_order_fee}（订单级费用快照），不读 oms_fee_item 配置，
     * 因此补录、比例项、停用的历史明细都能被如实计入。</p>
     *
     * @return key ∈ {PICKUP, DELIVERY, VALUE_ADDED} → 金额；无数据返回空 Map
     */
    private Map<String, BigDecimal> sumOrderFees(List<SettlementOrder> settlements) {
        List<String> orderIds = settlements.stream()
                .map(SettlementOrder::getOrderId)
                .filter(Objects::nonNull)
                .map(String::valueOf)
                .distinct()
                .collect(Collectors.toList());
        Map<String, BigDecimal> result = new HashMap<>();
        if (orderIds.isEmpty()) {
            return result;
        }
        List<OrderFee> fees = listOrderFees(orderIds);
        for (OrderFee fee : fees) {
            BigDecimal amount = fee.getAmount() == null ? BigDecimal.ZERO : fee.getAmount();
            String key = FreightBill.ITEM_PICKUP.equals(fee.getFeeCode()) ? FreightBill.ITEM_PICKUP
                    : FreightBill.ITEM_DELIVERY.equals(fee.getFeeCode()) ? FreightBill.ITEM_DELIVERY
                    : VALUE_ADDED_KEY;
            result.merge(key, amount, BigDecimal::add);
        }
        return result;
    }

    /**
     * 当前附加费合计：Σ oms_order_fee 的 提货/送货/增值 三类。
     *
     * <p>与账单快照（freight/pickup/delivery/valueAdded）不同，这里是实时重算值——
     * 出账后若有补录/调整，两者就会不等，需要人工确认差异原因。</p>
     */
    private BigDecimal currentSurcharge(List<SettlementOrder> settlements) {
        Map<String, BigDecimal> feeSum = sumOrderFees(settlements);
        return nullToZero(feeSum.get(FreightBill.ITEM_PICKUP))
                .add(nullToZero(feeSum.get(FreightBill.ITEM_DELIVERY)))
                .add(nullToZero(feeSum.get(VALUE_ADDED_KEY)));
    }

    /**
     * 对账差异额（唯一口径）：账单应收 − Σ结算单应收 − 当前附加费。
     *
     * <p>恒为 0 表示账单与单据一致。reconcile() 展示与 confirm() 落库共用本方法，
     * 避免出现两套差异算法（度量基线「结算准确率」取 confirm 落库的 diff_flag）。</p>
     */
    private BigDecimal computeDiff(FreightBill bill, List<SettlementOrder> settlements) {
        BigDecimal sum = settlements.stream()
                .map(s -> s.getReceivableAmount() == null ? BigDecimal.ZERO : s.getReceivableAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal billAmount = bill.getTotalAmount() == null ? BigDecimal.ZERO : bill.getTotalAmount();
        return billAmount.subtract(sum).subtract(currentSurcharge(settlements));
    }

    /**
     * 查这批订单的"已赔付"理赔（抽为独立方法便于单测覆写；只读展示，不参与 diff）。
     */
    protected List<OmsExceptionClaim> listCompensatedClaims(Set<Long> orderIds) {
        return exceptionClaimService.lambdaQuery()
                .eq(OmsExceptionClaim::getStatus, CLAIM_STATUS_COMPENSATED)
                .in(OmsExceptionClaim::getOrderId, orderIds)
                .list();
    }

    /**
     * 查这批订单的附加费明细（抽为独立方法便于单测覆写；生产走 oms_order_fee 全量，不按 source 过滤）。
     */
    protected List<OrderFee> listOrderFees(List<String> orderIds) {
        return orderFeeService.lambdaQuery()
                .in(OrderFee::getOrderId, orderIds)
                .list();
    }

    @Override
    public Map<String, Object> diffDetail(Long billId) {
        FreightBill bill = baseMapper.selectById(billId);
        if (bill == null) {
            return null;
        }
        BigDecimal receivable = bill.getTotalAmount() == null ? BigDecimal.ZERO : bill.getTotalAmount();
        LocalDateTime from = bill.getPeriodStart() == null ? null : bill.getPeriodStart().atStartOfDay();
        LocalDateTime to = bill.getPeriodEnd() == null ? null : bill.getPeriodEnd().plusDays(1).atStartOfDay();

        // ① 应付：账期内生成的承运商应付（全租户，不按客户拆分——应付实体没有客户字段）
        List<CarrierPayable> payables = (from == null || to == null) ? List.of()
                : carrierPayableService.lambdaQuery()
                        .ge(CarrierPayable::getCreateTime, from)
                        .lt(CarrierPayable::getCreateTime, to)
                        .list();
        BigDecimal payable = payables.stream()
                .map(p -> p.getAmount() == null ? BigDecimal.ZERO : p.getAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        // 其中尚未确认的部分是暂估成本，单独给出，避免把暂估当实数看
        BigDecimal payableUnconfirmed = payables.stream()
                .filter(p -> p.getStatus() != null && p.getStatus() == CarrierPayable.STATUS_PENDING)
                .map(p -> p.getAmount() == null ? BigDecimal.ZERO : p.getAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        // ② 赔付：账期内已赔付的理赔金额（全租户）
        List<OmsExceptionClaim> claims = (from == null || to == null) ? List.of()
                : exceptionClaimService.lambdaQuery()
                        .eq(OmsExceptionClaim::getStatus, CLAIM_STATUS_COMPENSATED)
                        .ge(OmsExceptionClaim::getCompensateTime, from)
                        .lt(OmsExceptionClaim::getCompensateTime, to)
                        .list();
        BigDecimal compensation = claims.stream()
                .map(c -> c.getCompensateAmount() == null ? BigDecimal.ZERO : c.getCompensateAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        // ③ 毛利 = 应收 − 应付 − 赔付；差额率以应收为分母
        BigDecimal grossProfit = receivable.subtract(payable).subtract(compensation);
        BigDecimal ratio = receivable.signum() == 0
                ? BigDecimal.ZERO
                : grossProfit.divide(receivable, 4, RoundingMode.HALF_UP);
        BigDecimal threshold = diffThreshold == null ? new BigDecimal("0.02") : diffThreshold;

        Map<String, Object> vo = new HashMap<>();
        vo.put("bill", bill);
        vo.put("receivable", receivable);
        vo.put("payable", payable);
        vo.put("payableUnconfirmed", payableUnconfirmed);
        vo.put("payableCount", payables.size());
        vo.put("compensation", compensation);
        vo.put("compensationCount", claims.size());
        vo.put("grossProfit", grossProfit);
        vo.put("ratio", ratio);
        vo.put("threshold", threshold);
        vo.put("overThreshold", ratio.abs().compareTo(threshold) > 0);
        vo.put("diffReason", bill.getDiffReason());
        vo.put("diffNote", bill.getDiffNote());
        // 口径声明随数据下发，防止前端或报表把"账期经营毛利"读成"客户对账差异"
        vo.put("scopeNote", "应付与赔付为账期全租户口径（应付只挂承运商与运输任务，没有客户字段），"
                + "本差额是账期经营毛利，不是客户账单与结算单之间的对账差异");
        return vo;
    }

    @Override
    public boolean markDiffReason(Long billId, String reason, String note, Long operatorId) {
        FreightBill bill = baseMapper.selectById(billId);
        if (bill == null) {
            log.warn("[账单] 标记差异原因失败：账单不存在: billId={}", billId);
            return false;
        }
        assertNotLocked(bill);
        if (FreightBillDiffReason.parse(reason) == null) {
            log.warn("[账单] 标记差异原因失败：枚举非法: billId={}, reason={}", billId, reason);
            return false;
        }
        FreightBill upd = new FreightBill();
        upd.setId(billId);
        upd.setDiffReason(reason);
        upd.setDiffNote(StringUtils.isBlank(note) ? null : StringUtils.left(note, 200));
        upd.setUpdateBy(operatorId);
        upd.setUpdateTime(LocalDateTime.now());
        if (baseMapper.updateById(upd) == 0) {
            log.warn("[账单] 标记差异原因失败：写入未生效（并发冲突或账单已被变更）: billId={}", billId);
            return false;
        }
        log.info("[账单] 差异原因已标记: billNo={}, reason={}, operator={}", bill.getBillNo(), reason, operatorId);
        return true;
    }

    @Override
    public IPage<FreightBill> page(Integer page, Integer pageSize, String billNo, String customerId, Integer status,
                                   String billType, String counterparty) {
        return lambdaQuery()
                .like(StringUtils.isNotBlank(billNo), FreightBill::getBillNo, billNo)
                .eq(StringUtils.isNotBlank(customerId), FreightBill::getCustomerId, customerId)
                .eq(status != null, FreightBill::getStatus, status)
                .eq(StringUtils.isNotBlank(billType), FreightBill::getBillType, billType)
                .like(StringUtils.isNotBlank(counterparty), FreightBill::getCounterparty, counterparty)
                .orderByDesc(FreightBill::getCreateTime)
                .page(new Page<>(PageQuery.normalizePage(page, pageSize),
                        PageQuery.normalizeSize(page, pageSize)));
    }

    @Override
    public IPage<FreightBill> statementPage(Integer page, Integer pageSize, String customerId, Integer status,
                                           String billType, String counterparty) {
        return lambdaQuery()
                .eq(FreightBill::getCustomerId, customerId)
                .ne(FreightBill::getStatus, FreightBill.STATUS_VOIDED)
                .eq(status != null, FreightBill::getStatus, status)
                .eq(StringUtils.isNotBlank(billType), FreightBill::getBillType, billType)
                .like(StringUtils.isNotBlank(counterparty), FreightBill::getCounterparty, counterparty)
                .orderByDesc(FreightBill::getCreateTime)
                .page(new Page<>(PageQuery.normalizePage(page, pageSize),
                        PageQuery.normalizeSize(page, pageSize)));
    }

    // ==================================================================
    // RPT-04 / RPT-05 账龄类报表（《79》卡 E ②③）
    // ==================================================================

    /** 坏账账龄门槛：账龄 &gt; 90 天视为坏账风险 */
    private static final int BAD_DEBT_DAYS = 90;

    @Override
    public Map<String, Object> receivableAging(LocalDate endDate) {
        LocalDate base = endDate == null ? LocalDate.now() : endDate;
        // 应收池：SQL 侧按客户分组聚合（含四档账龄桶），不再全量 load 历史账单进内存（P1-#14）
        List<Map<String, Object>> aggs = baseMapper.selectAgingAggregate(base);

        List<Map<String, Object>> rows = new java.util.ArrayList<>(aggs.size());
        BigDecimal totalReceivable = BigDecimal.ZERO;
        BigDecimal totalSettled = BigDecimal.ZERO;
        BigDecimal[] totalBucket = {BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO};
        long totalBillCount = 0L;

        for (Map<String, Object> agg : aggs) {
            String customerId = String.valueOf(agg.get("customerId"));
            BigDecimal receivable = decimal(agg.get("receivable"));
            BigDecimal settled = decimal(agg.get("settled"));
            BigDecimal outstanding = decimal(agg.get("outstanding"));
            totalBillCount += ((Number) agg.getOrDefault("billCount", 0L)).longValue();
            totalReceivable = totalReceivable.add(receivable);
            totalSettled = totalSettled.add(settled);
            totalBucket[0] = totalBucket[0].add(decimal(agg.get("bucket0To30")));
            totalBucket[1] = totalBucket[1].add(decimal(agg.get("bucket31To60")));
            totalBucket[2] = totalBucket[2].add(decimal(agg.get("bucket61To90")));
            totalBucket[3] = totalBucket[3].add(decimal(agg.get("bucketOver90")));

            Map<String, Object> row = new HashMap<>();
            row.put("customerId", customerId);
            row.put("billCount", ((Number) agg.getOrDefault("billCount", 0L)).longValue());
            row.put("receivable", receivable);
            row.put("settled", settled);
            row.put("outstanding", outstanding);
            row.put("bucket0To30", decimal(agg.get("bucket0To30")));
            row.put("bucket31To60", decimal(agg.get("bucket31To60")));
            row.put("bucket61To90", decimal(agg.get("bucket61To90")));
            row.put("bucketOver90", decimal(agg.get("bucketOver90")));
            row.put("repaymentRate", rate(settled, receivable));
            rows.add(row);
        }

        // 未核销金额大的客户排前面：催收优先级
        rows.sort((a, b) -> ((BigDecimal) b.get("outstanding")).compareTo((BigDecimal) a.get("outstanding")));

        Map<String, Object> total = new HashMap<>();
        total.put("billCount", totalBillCount);
        total.put("receivable", totalReceivable);
        total.put("settled", totalSettled);
        total.put("outstanding", totalReceivable.subtract(totalSettled));
        total.put("bucket0To30", totalBucket[0]);
        total.put("bucket31To60", totalBucket[1]);
        total.put("bucket61To90", totalBucket[2]);
        total.put("bucketOver90", totalBucket[3]);
        total.put("repaymentRate", rate(totalSettled, totalReceivable));

        Map<String, Object> vo = new HashMap<>();
        vo.put("rows", rows);
        vo.put("total", total);
        vo.put("endDate", base.toString());
        vo.put("collected", totalBillCount > 0);
        vo.put("scopeNote", "账龄基准=账单账期结束日 period_end；只有未核销金额参与账龄分桶；作废账单不计入应收。");
        return vo;
    }

    @Override
    public Map<String, Object> badDebt(LocalDate endDate) {
        LocalDate base = endDate == null ? LocalDate.now() : endDate;
        // 应收总额走 SQL 聚合；风险明细只查「账龄 > 90 天且未核销」的行，不再全量 load（P1-#14）
        BigDecimal totalReceivable = BigDecimal.ZERO;
        long totalBillCount = 0L;
        for (Map<String, Object> agg : baseMapper.selectAgingAggregate(base)) {
            totalReceivable = totalReceivable.add(decimal(agg.get("receivable")));
            totalBillCount += ((Number) agg.getOrDefault("billCount", 0L)).longValue();
        }
        List<FreightBill> riskBills = baseMapper.selectBadDebtRiskBills(base);

        BigDecimal riskAmount = BigDecimal.ZERO;
        List<Map<String, Object>> rows = new java.util.ArrayList<>();

        for (FreightBill bill : riskBills) {
            BigDecimal amount = nullToZero(bill.getTotalAmount());
            Integer status = bill.getStatus();
            int agingDays = (int) java.time.temporal.ChronoUnit.DAYS.between(bill.getPeriodEnd(), base);
            riskAmount = riskAmount.add(amount);
            Map<String, Object> row = new HashMap<>();
            row.put("billId", bill.getId());
            row.put("billNo", bill.getBillNo());
            row.put("customerId", bill.getCustomerId());
            row.put("periodStart", bill.getPeriodStart() == null ? null : bill.getPeriodStart().toString());
            row.put("periodEnd", bill.getPeriodEnd() == null ? null : bill.getPeriodEnd().toString());
            row.put("agingDays", agingDays);
            row.put("amount", amount);
            row.put("status", status);
            // 已在争议中的账单说明处置动作已做过，前端不再给"标记争议"按钮
            row.put("disputed", status == FreightBill.STATUS_DISPUTED);
            rows.add(row);
        }
        // 账龄长的排前面
        rows.sort((a, b) -> Integer.compare((Integer) b.get("agingDays"), (Integer) a.get("agingDays")));

        Map<String, Object> vo = new HashMap<>();
        vo.put("rows", rows);
        vo.put("riskAmount", riskAmount);
        vo.put("totalReceivable", totalReceivable);
        vo.put("riskRate", rate(riskAmount, totalReceivable));
        vo.put("badDebtDays", BAD_DEBT_DAYS);
        vo.put("endDate", base.toString());
        vo.put("collected", totalBillCount > 0);
        vo.put("scopeNote", "坏账风险=账龄超过 " + BAD_DEBT_DAYS + " 天仍未核销的账单金额；"
                + "处置动作只有「标记争议」，是否实际计提坏账属财务政策，系统不做。");
        return vo;
    }

    /** 比率，分母为 0 返回 null（页面显示"未采集/无应收"，不用 0 冒充） */
    private BigDecimal rate(BigDecimal numerator, BigDecimal denominator) {
        if (denominator == null || denominator.signum() == 0) {
            return null;
        }
        return nullToZero(numerator).divide(denominator, 4, RoundingMode.HALF_UP);
    }

    private BigDecimal nullToZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    /** SQL 聚合结果取值：COUNT/SUM 经 Map 透传可能是 Long/BigDecimal，统一转 BigDecimal */
    private BigDecimal decimal(Object value) {
        if (value == null) {
            return BigDecimal.ZERO;
        }
        if (value instanceof BigDecimal) {
            return (BigDecimal) value;
        }
        if (value instanceof Number) {
            return BigDecimal.valueOf(((Number) value).longValue());
        }
        return new BigDecimal(String.valueOf(value));
    }
}
