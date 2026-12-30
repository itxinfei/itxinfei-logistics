package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.PageQuery;
import com.itxinfei.logistics.entity.Order;
import com.itxinfei.logistics.entity.PayRefundApply;
import com.itxinfei.logistics.entity.PaymentOrder;
import com.itxinfei.logistics.entity.SettlementOrder;
import com.itxinfei.logistics.mapper.PayRefundApplyMapper;
import com.itxinfei.logistics.mapper.SettlementOrderMapper;
import com.itxinfei.logistics.service.IPayRefundApplyService;
import com.itxinfei.logistics.service.IPayService;
import com.itxinfei.logistics.service.IPaymentOrderService;
import com.itxinfei.logistics.service.IOrderService;
import com.itxinfei.logistics.state.StateTransitionValidator;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/**
 * 退款申请两级审批登记态服务实现（PAY-03，《137》）。
 *
 * <p>实现要点：
 * <ol>
 *   <li><b>状态只看状态机</b>：合法流转一律问 {@link StateTransitionValidator#validatePayRefundApplyTransition}，
 *       本类不写白名单。</li>
 *   <li><b>并发安全用条件更新</b>：初审/终审/作废/登记都带 {@code id + status=期望值} 条件，
 *       影响行数 0 即视为已被并发处理，提示刷新。</li>
 *   <li><b>发起防重复</b>：同一订单只允许一笔在途申请（状态 1/2），金额上限＝支付单金额 − 已登记合计。
 *       刻意<b>不建 order_id 唯一键</b>——部分退款允许多笔已完成登记。</li>
 *   <li><b>🔴 登记不碰渠道</b>（D-65 + Q-X46）：{@link #recordOffline} 只复用
 *       {@link IPayService#recordOfflineRefund} 做本地两写，绝不调用支付渠道 API，
 *       界面与文档一律表述为「线下退款已登记」，不得写成资金已原路退回。</li>
 * </ol>
 * </p>
 */
@Slf4j
@Service
public class PayRefundApplyServiceImpl extends ServiceImpl<PayRefundApplyMapper, PayRefundApply>
        implements IPayRefundApplyService {

    /** 申请单号前缀 */
    private static final String APPLY_NO_PREFIX = "RF";

    /** 日序号位数 */
    private static final int SEQ_DIGITS = 4;

    /** 生成申请单号的最多尝试次数（撞唯一键时重试换号） */
    private static final int APPLY_NO_MAX_RETRY = 3;

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Autowired
    private StateTransitionValidator stateTransitionValidator;

    @Autowired
    private IOrderService orderService;

    @Autowired
    private IPaymentOrderService paymentOrderService;

    @Autowired
    private SettlementOrderMapper settlementOrderMapper;

    @Autowired
    private IPayService payService;

    // ------------------------------------------------------------------
    // 发起
    // ------------------------------------------------------------------

    @Override
    public PayRefundApply submit(Map<String, Object> body, Long operatorId) {
        if (body == null) {
            throw new XfException("请求体不能为空", 400);
        }
        Long orderId = longValue(body.get("orderId"));
        if (orderId == null) {
            throw new XfException("订单ID不能为空", 400);
        }
        BigDecimal refundAmount = decimalValue(body.get("refundAmount"), "申请退款金额");
        if (refundAmount == null || refundAmount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new XfException("申请退款金额必须大于 0", 400);
        }

        Order order = orderService.getById(orderId);
        if (order == null) {
            throw new XfException("订单不存在", 404);
        }
        PaymentOrder paymentOrder = paymentOrderService.getOne(
                new LambdaQueryWrapper<PaymentOrder>().eq(PaymentOrder::getOrderId, orderId));
        if (paymentOrder == null) {
            throw new XfException("该订单没有支付单，无法发起退款", 400);
        }
        if (paymentOrder.getStatus() == null
                || paymentOrder.getStatus() != PaymentOrder.STATUS_PAID) {
            throw new XfException("仅已支付的订单可发起退款申请，当前支付单状态："
                    + PaymentOrderStatusNames.of(paymentOrder.getStatus()), 400);
        }

        // 防重复：同一订单只允许一笔在途（待初审/待终审）
        List<PayRefundApply> inFlight = list(new LambdaQueryWrapper<PayRefundApply>()
                .eq(PayRefundApply::getOrderId, orderId)
                .in(PayRefundApply::getStatus,
                        PayRefundApply.STATUS_PENDING_FIRST, PayRefundApply.STATUS_PENDING_FINAL));
        if (inFlight != null && !inFlight.isEmpty()) {
            throw new XfException("该订单已有在途退款申请，请先处理或作废后再发起", 400);
        }

        // 金额上限：支付单金额 − 已登记线下退款合计
        BigDecimal paidAmount = paymentOrder.getAmount() == null ? BigDecimal.ZERO : paymentOrder.getAmount();
        BigDecimal recorded = sumRecorded(paymentOrder.getId());
        BigDecimal available = paidAmount.subtract(recorded);
        if (refundAmount.compareTo(available) > 0) {
            throw new XfException("申请退款金额超出可退余额 " + available.toPlainString() + " 元", 400);
        }

        BigDecimal reverseAmount = decimalValue(body.get("reverseAmount"), "冲正金额");
        String reverseReason = strValue(body.get("reverseReason"));

        // 账单已对账/已核销：必须先说清怎么冲正，否则账单口径无法自洽
        if (billLocked(orderId)) {
            if (reverseAmount == null || reverseAmount.compareTo(BigDecimal.ZERO) <= 0) {
                throw new XfException("该订单账单已对账或已核销，必须填写冲正金额", 400);
            }
            if (StringUtils.isBlank(reverseReason)) {
                throw new XfException("该订单账单已对账或已核销，必须填写冲正原因", 400);
            }
        }

        LocalDateTime now = LocalDateTime.now();
        PayRefundApply entity = new PayRefundApply();
        entity.setOrderId(orderId);
        entity.setPaymentOrderId(paymentOrder.getId());
        entity.setPayNo(paymentOrder.getPayNo());
        entity.setPayChannel(paymentOrder.getPayChannel());
        entity.setRefundAmount(refundAmount);
        entity.setRefundReason(strValue(body.get("refundReason")));
        entity.setStatus(PayRefundApply.STATUS_PENDING_FIRST);
        entity.setReverseAmount(reverseAmount);
        entity.setReverseReason(reverseReason);
        entity.setCreateBy(operatorId);
        entity.setCreateTime(now);
        entity.setUpdateBy(operatorId);
        entity.setUpdateTime(now);

        DuplicateKeyException last = null;
        for (int attempt = 0; attempt < APPLY_NO_MAX_RETRY; attempt++) {
            entity.setApplyNo(nextApplyNo());
            try {
                save(entity);
                last = null;
                break;
            } catch (DuplicateKeyException e) {
                // 并发下同一日序号被抢：换一个号重试，仍失败才暴露给上层
                last = e;
            }
        }
        if (last != null) {
            throw new XfException("退款申请单号生成冲突，请重试", 409);
        }

        log.info("[退款申请] 已发起: applyNo={}, orderId={}, payId={}, amount={}, operator={}",
                entity.getApplyNo(), orderId, paymentOrder.getId(), refundAmount, operatorId);
        return entity;
    }

    // ------------------------------------------------------------------
    // 查询
    // ------------------------------------------------------------------

    @Override
    public Page<PayRefundApply> page(Integer page, Integer pageSize, String status, String orderId,
                                    String keyword, String beginTime, String endTime) {
        String st = StringUtils.trimToNull(status);
        String kw = StringUtils.trimToNull(keyword);
        Long oid = StringUtils.trimToNull(orderId) == null ? null : longValue(orderId);
        LambdaQueryWrapper<PayRefundApply> wrapper = new LambdaQueryWrapper<PayRefundApply>()
                .eq(st != null, PayRefundApply::getStatus, st)
                .eq(oid != null, PayRefundApply::getOrderId, oid)
                .like(kw != null, PayRefundApply::getApplyNo, kw)
                .ge(StringUtils.trimToNull(beginTime) != null,
                        PayRefundApply::getCreateTime, parseBegin(beginTime))
                .le(StringUtils.trimToNull(endTime) != null,
                        PayRefundApply::getCreateTime, parseEnd(endTime))
                .orderByDesc(PayRefundApply::getCreateTime)
                .orderByDesc(PayRefundApply::getId);
        return page(new Page<>(PageQuery.normalizePage(page, pageSize),
                PageQuery.normalizeSize(page, pageSize)), wrapper);
    }

    @Override
    public PayRefundApply detail(Long id) {
        PayRefundApply entity = getById(id);
        if (entity == null) {
            throw new XfException("退款申请不存在", 404);
        }
        return entity;
    }

    // ------------------------------------------------------------------
    // 两级审批
    // ------------------------------------------------------------------

    @Override
    @Transactional(rollbackFor = Exception.class)
    public PayRefundApply firstReview(Long id, boolean pass, String remark, Long operatorId) {
        PayRefundApply entity = mustGet(id);
        int target = pass ? PayRefundApply.STATUS_PENDING_FINAL : PayRefundApply.STATUS_REJECTED;
        requireTransition(entity.getStatus(), target);
        if (!pass && StringUtils.isBlank(remark)) {
            throw new XfException("驳回原因必填", 400);
        }
        LocalDateTime now = LocalDateTime.now();
        // 用补丁实体承载要写的列（MP 的 update(entity, wrapper) 按非空字段拼 SET），
        // 条件只放 id + 期望状态，保证并发下只有抢到状态的人能写进去
        PayRefundApply patch = new PayRefundApply();
        patch.setId(id);
        patch.setStatus(target);
        patch.setFirstReviewer(operatorId);
        patch.setFirstReviewTime(now);
        patch.setFirstReviewRemark(remark);
        if (!pass) {
            patch.setRejectReason(remark);
        }
        patch.setUpdateBy(operatorId);
        patch.setUpdateTime(now);
        boolean updated = baseMapper.update(patch, new LambdaUpdateWrapper<PayRefundApply>()
                .eq(PayRefundApply::getId, id)
                .eq(PayRefundApply::getStatus, PayRefundApply.STATUS_PENDING_FIRST)) == 1;
        if (!updated) {
            throw new XfException("申请单状态已变更，请刷新重试", 409);
        }
        log.info("[退款申请] 初审{}: applyNo={}, operator={}", pass ? "通过" : "驳回",
                entity.getApplyNo(), operatorId);
        return mustGet(id);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public PayRefundApply finalReview(Long id, boolean pass, String remark, Long operatorId) {
        PayRefundApply entity = mustGet(id);
        int target = pass ? PayRefundApply.STATUS_APPROVED : PayRefundApply.STATUS_REJECTED;
        requireTransition(entity.getStatus(), target);
        if (!pass && StringUtils.isBlank(remark)) {
            throw new XfException("驳回原因必填", 400);
        }
        // 禁止自审自批：同一个人不能既做初审又做终审
        if (pass && entity.getFirstReviewer() != null && entity.getFirstReviewer().equals(operatorId)) {
            throw new XfException("初审与终审不能为同一人", 400);
        }
        LocalDateTime now = LocalDateTime.now();
        PayRefundApply patch = new PayRefundApply();
        patch.setId(id);
        patch.setStatus(target);
        patch.setFinalReviewer(operatorId);
        patch.setFinalReviewTime(now);
        patch.setFinalReviewRemark(remark);
        if (!pass) {
            patch.setRejectReason(remark);
        }
        patch.setUpdateBy(operatorId);
        patch.setUpdateTime(now);
        boolean updated = baseMapper.update(patch, new LambdaUpdateWrapper<PayRefundApply>()
                .eq(PayRefundApply::getId, id)
                .eq(PayRefundApply::getStatus, PayRefundApply.STATUS_PENDING_FINAL)) == 1;
        if (!updated) {
            throw new XfException("申请单状态已变更，请刷新重试", 409);
        }
        log.info("[退款申请] 终审{}: applyNo={}, operator={}", pass ? "通过" : "驳回",
                entity.getApplyNo(), operatorId);
        return mustGet(id);
    }

    // ------------------------------------------------------------------
    // 作废
    // ------------------------------------------------------------------

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int cancel(Long id, String reason, Long operatorId) {
        PayRefundApply entity = mustGet(id);
        requireTransition(entity.getStatus(), PayRefundApply.STATUS_CANCELLED);
        if (entity.getCreateBy() == null || operatorId == null
                || !entity.getCreateBy().equals(operatorId)) {
            throw new XfException("仅申请人本人可作废", 400);
        }
        if (StringUtils.isBlank(reason)) {
            throw new XfException("作废原因必填", 400);
        }
        LocalDateTime now = LocalDateTime.now();
        PayRefundApply patch = new PayRefundApply();
        patch.setId(id);
        patch.setStatus(PayRefundApply.STATUS_CANCELLED);
        patch.setRejectReason(reason);
        patch.setUpdateBy(operatorId);
        patch.setUpdateTime(now);
        boolean updated = baseMapper.update(patch, new LambdaUpdateWrapper<PayRefundApply>()
                .eq(PayRefundApply::getId, id)
                .eq(PayRefundApply::getStatus, entity.getStatus())) == 1;
        if (!updated) {
            throw new XfException("申请单状态已变更，请刷新重试", 409);
        }
        log.info("[退款申请] 已作废: applyNo={}, operator={}, reason={}",
                entity.getApplyNo(), operatorId, reason);
        return 1;
    }

    // ------------------------------------------------------------------
    // 登记线下退款
    // ------------------------------------------------------------------

    @Override
    @Transactional(rollbackFor = Exception.class)
    public PayRefundApply recordOffline(Long id, Map<String, Object> body, Long operatorId) {
        PayRefundApply entity = mustGet(id);
        requireTransition(entity.getStatus(), PayRefundApply.STATUS_REFUND_RECORDED);
        if (body == null) {
            throw new XfException("请求体不能为空", 400);
        }
        String voucherNo = strValue(body.get("voucherNo"));
        if (StringUtils.isBlank(voucherNo)) {
            throw new XfException("线下退款凭证号/回单号必填", 400);
        }
        BigDecimal actualAmount = decimalValue(body.get("actualRefundAmount"), "实际退款金额");
        if (actualAmount == null || actualAmount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new XfException("实际退款金额必须大于 0", 400);
        }
        BigDecimal reverseAmount = decimalValue(body.get("reverseAmount"), "冲正金额");
        String reverseReason = strValue(body.get("reverseReason"));
        if (billLocked(entity.getOrderId())) {
            if (reverseAmount == null || reverseAmount.compareTo(BigDecimal.ZERO) <= 0) {
                throw new XfException("该订单账单已对账或已核销，必须填写冲正金额", 400);
            }
            if (StringUtils.isBlank(reverseReason)) {
                throw new XfException("该订单账单已对账或已核销，必须填写冲正原因", 400);
            }
        }

        PaymentOrder paymentOrder = entity.getPaymentOrderId() == null
                ? null : paymentOrderService.getById(entity.getPaymentOrderId());
        if (paymentOrder == null) {
            throw new XfException("支付单不存在，无法登记", 404);
        }

        // 先占用状态（CAS），再由支付服务做本地两写；任一步失败整体回滚
        LocalDateTime now = LocalDateTime.now();
        PayRefundApply patch = new PayRefundApply();
        patch.setId(id);
        patch.setStatus(PayRefundApply.STATUS_REFUND_RECORDED);
        patch.setVoucherNo(voucherNo);
        patch.setVoucherUrl(strValue(body.get("voucherUrl")));
        patch.setActualRefundAmount(actualAmount);
        patch.setReverseAmount(reverseAmount);
        patch.setReverseReason(reverseReason);
        patch.setRefundFinishTime(now);
        patch.setUpdateBy(operatorId);
        patch.setUpdateTime(now);
        boolean claimed = baseMapper.update(patch, new LambdaUpdateWrapper<PayRefundApply>()
                .eq(PayRefundApply::getId, id)
                .eq(PayRefundApply::getStatus, PayRefundApply.STATUS_APPROVED)) == 1;
        if (!claimed) {
            throw new XfException("申请单状态已变更，请刷新重试", 409);
        }

        boolean localDone = payService.recordOfflineRefund(paymentOrder, actualAmount, operatorId);
        if (!localDone) {
            // 回滚本次登记：支付单已非「已支付」（被渠道退款链抢先或并发动过）
            throw new XfException("支付单状态已变化，登记未生效，请刷新核对", 409);
        }

        log.info("[退款申请] 线下退款已登记（登记态，未调用渠道）: applyNo={}, payId={}, orderId={}, actualAmount={}, operator={}",
                entity.getApplyNo(), paymentOrder.getId(), entity.getOrderId(), actualAmount, operatorId);
        return mustGet(id);
    }

    // ------------------------------------------------------------------
    // 内部工具
    // ------------------------------------------------------------------

    private PayRefundApply mustGet(Long id) {
        PayRefundApply entity = id == null ? null : getById(id);
        if (entity == null) {
            throw new XfException("退款申请不存在", 404);
        }
        return entity;
    }

    private void requireTransition(Integer current, int target) {
        if (!stateTransitionValidator.validatePayRefundApplyTransition(current, target)) {
            throw new XfException("当前状态不允许该操作，请刷新重试", 400);
        }
    }

    /** 该订单已登记线下退款的合计金额（状态=已完成） */
    private BigDecimal sumRecorded(String paymentOrderId) {
        List<PayRefundApply> done = list(new LambdaQueryWrapper<PayRefundApply>()
                .eq(PayRefundApply::getPaymentOrderId, paymentOrderId)
                .eq(PayRefundApply::getStatus, PayRefundApply.STATUS_REFUND_RECORDED));
        BigDecimal sum = BigDecimal.ZERO;
        for (PayRefundApply item : done) {
            if (item.getActualRefundAmount() != null) {
                sum = sum.add(item.getActualRefundAmount());
            }
        }
        return sum;
    }

    /**
     * 账单是否已锁定口径：结算单处于「已对账(1)/已核销(2)」即视为已出账，
     * 退款必须带冲正说明，避免账单与退款两本账对不上。
     */
    private boolean billLocked(Long orderId) {
        if (orderId == null) {
            return false;
        }
        List<SettlementOrder> bills = settlementOrderMapper.selectList(
                new LambdaQueryWrapper<SettlementOrder>().eq(SettlementOrder::getOrderId, orderId));
        for (SettlementOrder bill : bills) {
            Integer st = bill.getStatus();
            if (st != null
                    && (st == SettlementOrder.STATUS_RECONCILED || st == SettlementOrder.STATUS_SETTLED)) {
                return true;
            }
        }
        return false;
    }

    /** 生成 RF + yyyyMMdd + 4 位日序号；并发撞号由唯一索引兜住并重试 */
    private String nextApplyNo() {
        String day = LocalDate.now().format(DATE_FMT);
        String prefix = APPLY_NO_PREFIX + day;
        List<PayRefundApply> today = list(new LambdaQueryWrapper<PayRefundApply>()
                .likeRight(PayRefundApply::getApplyNo, prefix));
        int max = 0;
        for (PayRefundApply item : today) {
            String no = item.getApplyNo();
            if (no == null || no.length() != prefix.length() + SEQ_DIGITS) {
                continue;
            }
            try {
                max = Math.max(max, Integer.parseInt(no.substring(prefix.length())));
            } catch (NumberFormatException ignored) {
                // 非本规则生成的单号（历史数据）不参与计数
            }
        }
        int seq = max + 1;
        if (seq > 9999) {
            throw new XfException("当日退款申请已达上限，请明日再发起", 409);
        }
        return prefix + StringUtils.leftPad(String.valueOf(seq), SEQ_DIGITS, '0');
    }

    private LocalDateTime parseBegin(String value) {
        String v = StringUtils.trimToNull(value);
        if (v == null) {
            return null;
        }
        if (v.length() == 10) {
            return LocalDate.parse(v).atStartOfDay();
        }
        return LocalDateTime.parse(v, TIME_FMT);
    }

    private LocalDateTime parseEnd(String value) {
        String v = StringUtils.trimToNull(value);
        if (v == null) {
            return null;
        }
        if (v.length() == 10) {
            return LocalDate.parse(v).atTime(23, 59, 59);
        }
        return LocalDateTime.parse(v, TIME_FMT);
    }

    private Long longValue(Object value) {
        if (value == null || StringUtils.isBlank(value.toString())) {
            return null;
        }
        try {
            return Long.parseLong(value.toString().trim());
        } catch (NumberFormatException e) {
            throw new XfException("ID 格式不正确", 400);
        }
    }

    private BigDecimal decimalValue(Object value, String label) {
        if (value == null || StringUtils.isBlank(value.toString())) {
            return null;
        }
        try {
            return new BigDecimal(value.toString().trim());
        } catch (NumberFormatException e) {
            throw new XfException(label + "格式不正确", 400);
        }
    }

    private String strValue(Object value) {
        return value == null ? null : StringUtils.trimToNull(value.toString());
    }

    /** 支付单状态名（仅用于错误提示） */
    private static final class PaymentOrderStatusNames {
        static String of(Integer status) {
            if (status == null) {
                return "未知";
            }
            switch (status) {
                case 0:
                    return "待支付";
                case 1:
                    return "已支付";
                case 2:
                    return "已关闭";
                case 3:
                    return "已退款";
                case 4:
                    return "退款中";
                default:
                    return String.valueOf(status);
            }
        }
    }
}
