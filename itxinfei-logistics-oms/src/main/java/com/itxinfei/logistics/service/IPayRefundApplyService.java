package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.entity.PayRefundApply;

import java.util.Map;

/**
 * 退款申请两级审批登记态服务（PAY-03，《137》）。
 *
 * <p>链：发起（待初审）→ 初审（通过转待终审 / 驳回）→ 终审（通过转审批通过 / 驳回）
 * → 登记线下退款（已完成）。两级审批、两状态位，禁止单人一键通过。</p>
 *
 * <p><b>登记态口径</b>（D-65 + Q-X46）：真实支付渠道挂起，本服务只落地登记数据，
 * 「登记线下退款」只做本地状态置位，不调用任何渠道 API，不构成资金闭环。</p>
 *
 * <p>状态流转唯一真源＝{@code StateTransitionValidator#PAY_REFUND_APPLY_TRANSITIONS}。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
public interface IPayRefundApplyService {

    /**
     * 发起退款申请（落库为「待初审」）。
     *
     * <p>校验顺序：订单存在 → 支付单存在且为已支付 → 无在途申请（状态 1/2）→
     * 申请金额 ≤ 支付单金额 − 已登记合计 → 若账单已对账/已核销则冲正金额与原因必填。</p>
     *
     * @param body       请求体（orderId、refundAmount、refundReason、reverseAmount、reverseReason）
     * @param operatorId 发起人（解密后 userId，可空）
     * @return 已落库的申请单
     */
    PayRefundApply submit(Map<String, Object> body, Long operatorId);

    /**
     * 分页查询：状态/订单ID/关键字（申请单号模糊）/发起时间区间。
     */
    Page<PayRefundApply> page(Integer page, Integer pageSize, String status, String orderId,
                             String keyword, String beginTime, String endTime);

    /** 详情（不存在抛 404） */
    PayRefundApply detail(Long id);

    /**
     * 初审：仅「待初审」可操作。pass=true 转「待终审」；pass=false 转「已驳回」（原因必填）。
     *
     * @return 更新后的申请单
     */
    PayRefundApply firstReview(Long id, boolean pass, String remark, Long operatorId);

    /**
     * 终审：仅「待终审」可操作。pass=true 转「审批通过」；pass=false 转「已驳回」（原因必填）。
     *
     * @return 更新后的申请单
     */
    PayRefundApply finalReview(Long id, boolean pass, String remark, Long operatorId);

    /**
     * 作废：仅「待初审/待终审」可作废，且只允许发起人本人（并发靠 CAS）。
     *
     * @return 影响行数（0 表示状态或发起人非本人）
     */
    int cancel(Long id, String reason, Long operatorId);

    /**
     * 登记线下退款：仅「审批通过」可操作。凭证号与实际退款金额必填；
     * 账单已对账/已核销时冲正金额与原因必填。成功后置「已完成」并联动支付单/订单。
     *
     * <p>绝不调用支付渠道 API；只把「支付单置已退款 + 订单联动已退款」放进本地短事务。</p>
     *
     * @return 更新后的申请单
     */
    PayRefundApply recordOffline(Long id, Map<String, Object> body, Long operatorId);
}
