package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.entity.OmsCustomerCreditAccount;
import com.itxinfei.logistics.entity.Order;
import com.itxinfei.logistics.enums.OrderPaymentStatus;
import com.itxinfei.logistics.enums.OrderStatus;
import com.itxinfei.logistics.enums.SettlementMode;
import com.itxinfei.logistics.mapper.OmsCustomerCreditAccountMapper;
import com.itxinfei.logistics.service.IOrderPaymentGateService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;

/**
 * C1 支付闸门实现（3PL 口径，D1=C，不实现 COD）
 *
 * <p>开关 {@code pay.gate.enabled}（默认 false）关闭时完全不介入，保持原行为；
 * 打开后只拦「进入调度 / 取件 / 签收」的目标状态，取消等其它流转不受影响。
 * 判定只读 oms_order 与 oms_customer_credit_account，不写表、不改状态机流转图。</p>
 */
@Slf4j
@Service
public class OrderPaymentGateServiceImpl implements IOrderPaymentGateService {

    /**
     * 受闸门保护的目标状态：取件(2)、装车(5)、运输中(6)、出库(7)、待派送(8)、派送中(9)、签收(10)。
     *
     * <p>刻意不含网点入库(4)：自寄订单 3→4 是实物交件，且 6→4 中转回库属于回退，
     * 拦这两条会把在途件卡死，与「不得进入调度/取件/签收」的口径不符。</p>
     */
    private static final Set<Integer> GATED_TARGET_STATUSES = Set.of(
            OrderStatus.PICKED_UP.getCode(),
            OrderStatus.FOR_LOADING.getCode(),
            OrderStatus.IN_TRANSIT.getCode(),
            OrderStatus.OUTLETS_EX_WAREHOUSE.getCode(),
            OrderStatus.TO_BE_DISPATCHED.getCode(),
            OrderStatus.DISPATCHING.getCode(),
            OrderStatus.RECEIVED.getCode());

    /** 闸门开关：默认关闭（灰度），关闭时保持历史行为 */
    @Value("${pay.gate.enabled:false}")
    private boolean enabled;

    /** 月结客户未配置授信额度时的兜底额度（元），默认 5 万 */
    @Value("${pay.gate.default-credit-limit:50000}")
    private BigDecimal defaultCreditLimit = new BigDecimal("50000");

    /** 月结客户未配置账期天数时的兜底账期（天），默认 30 */
    @Value("${pay.gate.default-credit-term:30}")
    private int defaultCreditTerm = 30;

    @Autowired
    private OmsCustomerCreditAccountMapper creditAccountMapper;

    @Override
    public void assertTransitionAllowed(Order current, Integer targetStatus) {
        if (!enabled || current == null || targetStatus == null) {
            return;
        }
        if (!GATED_TARGET_STATUSES.contains(targetStatus)) {
            return;
        }
        // 已支付订单不受闸门约束（含签约客户先付款的场景）
        if (OrderPaymentStatus.PAID.getStatus().equals(current.getPaymentStatus())) {
            return;
        }

        OmsCustomerCreditAccount account = findPostpaidAccount(current.getMemberId());
        if (account == null) {
            // 散客（无会员）或未配置月结账户/账户停用：按预付处理，fail-closed
            throw reject("订单[" + current.getId() + "]为预付(散客)订单，支付状态为["
                    + payStatusText(current.getPaymentStatus()) + "]，支付完成前禁止进入调度/取件/签收");
        }
        checkPostpaid(current, account);
    }

    /**
     * 签约客户授信/账期校验
     */
    private void checkPostpaid(Order current, OmsCustomerCreditAccount account) {
        BigDecimal limit = account.getCreditLimit() != null ? account.getCreditLimit() : defaultCreditLimit;
        BigDecimal used = account.getCreditUsed() != null ? account.getCreditUsed() : BigDecimal.ZERO;
        BigDecimal amount = current.getAmount() != null ? current.getAmount() : BigDecimal.ZERO;
        if (used.add(amount).compareTo(limit) > 0) {
            throw reject("签约客户[" + account.getMemberId() + "]授信不足：已用授信[" + used.toPlainString()
                    + "] + 本单[" + amount.toPlainString() + "] 超过授信额度[" + limit.toPlainString()
                    + "]，订单[" + current.getId() + "]禁止进入调度/取件/签收");
        }

        int term = account.getCreditTerm() != null && account.getCreditTerm() > 0
                ? account.getCreditTerm() : defaultCreditTerm;
        LocalDate periodStart = account.getPeriodStart();
        // period_start 为空表示该账户不设账期约束（新签客户尚未起账期）
        if (periodStart != null && LocalDate.now().isAfter(periodStart.plusDays(term))) {
            throw reject("签约客户[" + account.getMemberId() + "]已超账期：账期起[" + periodStart
                    + "] + " + term + " 天已过期，订单[" + current.getId() + "]禁止进入调度/取件/签收");
        }
    }

    @Override
    public SettlementMode resolveSettlementMode(Order order) {
        if (order == null) {
            return SettlementMode.UNKNOWN;
        }
        if (order.getMemberId() == null) {
            // 散客：无会员即无月结关系
            return SettlementMode.PREPAID;
        }
        try {
            return findPostpaidAccount(order.getMemberId()) != null
                    ? SettlementMode.POSTPAID : SettlementMode.PREPAID;
        } catch (Exception e) {
            // 快照失败不阻断签收：落 UNKNOWN，由结算侧兜底
            log.warn("[结算方式快照] 解析失败，回落 UNKNOWN: memberId={}", order.getMemberId(), e);
            return SettlementMode.UNKNOWN;
        }
    }

    /**
     * 查询启用中的月结账户；无会员、无账户、账户停用或非月结一律返回 null（按预付处理）
     */    private OmsCustomerCreditAccount findPostpaidAccount(Long memberId) {
        if (memberId == null) {
            return null;
        }
        LambdaQueryWrapper<OmsCustomerCreditAccount> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(OmsCustomerCreditAccount::getMemberId, memberId)
                .eq(OmsCustomerCreditAccount::getSettleType, OmsCustomerCreditAccount.SETTLE_TYPE_POSTPAID)
                .eq(OmsCustomerCreditAccount::getStatus, OmsCustomerCreditAccount.STATUS_ENABLED);
        return creditAccountMapper.selectOne(wrapper);
    }

    private String payStatusText(Integer paymentStatus) {
        OrderPaymentStatus status = OrderPaymentStatus.getEnumByStatus(paymentStatus);
        return status == null ? "未知(" + paymentStatus + ")" : status.getName();
    }

    private XfException reject(String reason) {
        log.warn("[支付闸门] 拦截订单状态推进: {}", reason);
        return new XfException(reason);
    }
}
