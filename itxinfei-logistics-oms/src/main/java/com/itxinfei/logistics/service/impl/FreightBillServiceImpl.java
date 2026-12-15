package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.common.CustomIdGenerator;
import com.itxinfei.logistics.entity.CarrierPayable;
import com.itxinfei.logistics.entity.FreightBill;
import com.itxinfei.logistics.entity.FreightBillDiffReason;
import com.itxinfei.logistics.entity.OmsExceptionClaim;
import com.itxinfei.logistics.entity.SettlementOrder;
import com.itxinfei.logistics.mapper.FreightBillMapper;
import com.itxinfei.logistics.service.ICarrierPayableService;
import com.itxinfei.logistics.service.IExceptionClaimService;
import com.itxinfei.logistics.service.IFreightBillService;
import com.itxinfei.logistics.service.ISettlementOrderService;
import com.itxinfei.logistics.common.utils.PageQuery;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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
    private CustomIdGenerator idGenerator;

    /** 毛利差额率告警阈值（默认 2%，可用 finance.reconcile.diff-threshold 覆盖） */
    @Value("${finance.reconcile.diff-threshold:0.02}")
    private BigDecimal diffThreshold;

    /** 理赔"已赔付"状态（真源在 StateTransitionValidator#validateExceptionClaimTransition） */
    private static final int CLAIM_STATUS_COMPENSATED = 3;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public FreightBill generate(String customerId, LocalDate periodStart, LocalDate periodEnd, Long operatorId) {
        if (customerId == null || customerId.isBlank() || periodStart == null || periodEnd == null) {
            throw new IllegalArgumentException("客户id与账期起止不能为空");
        }
        if (periodEnd.isBefore(periodStart)) {
            throw new IllegalArgumentException("账期起止不合法（结束早于开始）");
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
        List<SettlementOrder> settlements = settlementOrderService.lambdaQuery()
                .eq(SettlementOrder::getSettleObjectId, customerId)
                .eq(SettlementOrder::getDirection, SettlementOrder.DIRECTION_RECEIVABLE)
                .in(SettlementOrder::getStatus, SettlementOrder.STATUS_PENDING, SettlementOrder.STATUS_RECONCILED)
                .isNull(SettlementOrder::getBillId)
                .ge(SettlementOrder::getPeriodStart, periodStart)
                .le(SettlementOrder::getPeriodStart, periodEnd)
                .list();
        if (settlements.isEmpty()) {
            log.warn("[账单] 账期内无可归集的应收结算单: customerId={}, period={}~{}", customerId, periodStart, periodEnd);
            return null;
        }

        // ③ 落账单（雪花id预生成，bill_no 落库前确定）
        Long billId = idGenerator.nextId(new FreightBill());
        BigDecimal total = settlements.stream()
                .map(s -> s.getReceivableAmount() == null ? BigDecimal.ZERO : s.getReceivableAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        LocalDateTime now = LocalDateTime.now();
        FreightBill bill = new FreightBill();
        bill.setId(billId);
        bill.setBillNo("FB" + billId);
        bill.setCustomerId(customerId);
        bill.setPeriodStart(periodStart);
        bill.setPeriodEnd(periodEnd);
        bill.setOrderCount(settlements.size());
        bill.setTotalAmount(total);
        bill.setStatus(FreightBill.STATUS_PENDING);
        bill.setCreateBy(operatorId);
        bill.setCreateTime(now);
        bill.setUpdateBy(operatorId);
        bill.setUpdateTime(now);
        baseMapper.insert(bill);

        // ④ 回写结算单 bill_id（只回写本次归集的、仍为待对账/已对账且未归账的，避免覆盖他人并发归集）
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
        log.info("[账单] 生成成功: billNo={}, customerId={}, 归集结算单={} 笔, 应收总额={}",
                bill.getBillNo(), customerId, settlements.size(), total);
        return bill;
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
        BigDecimal billAmount = bill.getTotalAmount() == null ? BigDecimal.ZERO : bill.getTotalAmount();
        // 差异标记：账单应收 vs Σ结算单应收（应恒为 0；非 0 仅展示，不自动改）
        BigDecimal diff = billAmount.subtract(sum);

        Map<String, Object> vo = new HashMap<>();
        vo.put("bill", bill);
        vo.put("settlements", settlements);
        vo.put("sumReceivable", sum);
        vo.put("diff", diff);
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
        LocalDateTime now = LocalDateTime.now();
        FreightBill upd = new FreightBill();
        upd.setId(billId);
        upd.setStatus(FreightBill.STATUS_CONFIRMED);
        upd.setUpdateBy(operatorId);
        upd.setUpdateTime(now);
        baseMapper.updateById(upd);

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
        LocalDateTime now = LocalDateTime.now();
        FreightBill upd = new FreightBill();
        upd.setId(billId);
        upd.setStatus(FreightBill.STATUS_WRITTEN_OFF);
        upd.setUpdateBy(operatorId);
        upd.setUpdateTime(now);
        baseMapper.updateById(upd);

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

        LocalDateTime now = LocalDateTime.now();
        FreightBill upd = new FreightBill();
        upd.setId(billId);
        upd.setStatus(FreightBill.STATUS_VOIDED);
        upd.setVoidBy(operatorId);
        upd.setVoidTime(now);
        upd.setVoidReason(StringUtils.left(reason, 200));
        upd.setUpdateBy(operatorId);
        upd.setUpdateTime(now);
        baseMapper.updateById(upd);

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

        LocalDateTime now = LocalDateTime.now();
        FreightBill upd = new FreightBill();
        upd.setId(billId);
        upd.setStatus(FreightBill.STATUS_DISPUTED);
        upd.setDisputeReason(StringUtils.left(reason, 200));
        upd.setUpdateBy(operatorId);
        upd.setUpdateTime(now);
        baseMapper.updateById(upd);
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
        LocalDateTime now = LocalDateTime.now();
        FreightBill upd = new FreightBill();
        upd.setId(billId);
        // 回到已确认（可继续核销），清空争议原因
        upd.setStatus(FreightBill.STATUS_CONFIRMED);
        upd.setDisputeReason(null);
        upd.setUpdateBy(operatorId);
        upd.setUpdateTime(now);
        baseMapper.updateById(upd);
        log.info("[账单] 解除争议成功: billNo={}, operator={} (4→1)", bill.getBillNo(), operatorId);
        return true;
    }

    @Override
    public List<SettlementOrder> listSettlements(Long billId) {
        return settlementOrderService.lambdaQuery()
                .eq(SettlementOrder::getBillId, billId)
                .orderByDesc(SettlementOrder::getCreateTime)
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
        baseMapper.updateById(upd);
        log.info("[账单] 差异原因已标记: billNo={}, reason={}, operator={}", bill.getBillNo(), reason, operatorId);
        return true;
    }

    @Override
    public IPage<FreightBill> page(Integer page, Integer pageSize, String billNo, String customerId, Integer status) {
        return lambdaQuery()
                .like(StringUtils.isNotBlank(billNo), FreightBill::getBillNo, billNo)
                .eq(StringUtils.isNotBlank(customerId), FreightBill::getCustomerId, customerId)
                .eq(status != null, FreightBill::getStatus, status)
                .orderByDesc(FreightBill::getCreateTime)
                .page(new Page<>(PageQuery.normalizePage(page, pageSize),
                        PageQuery.normalizeSize(page, pageSize)));
    }
}
