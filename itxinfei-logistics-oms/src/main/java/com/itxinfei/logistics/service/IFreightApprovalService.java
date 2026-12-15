package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.itxinfei.logistics.entity.FreightApproval;

import java.util.List;

/**
 * 客户运费审批单 Service（《79》卡 H-4 / POD-08 FR-104）
 *
 * <p>🔴 D-27：审批通过只做内部记账与留痕，<b>不触发任何支付动作</b>；
 * 打款仍走 POD-05 结算 + 支付渠道（支付侧挂起）。</p>
 */
public interface IFreightApprovalService extends IService<FreightApproval> {

    /**
     * 按账单提交审批申请。
     *
     * @param billId   账单id
     * @param note     申请说明（可空，最多 200 字）
     * @param operator 申请人（登录人）
     * @return 新建的审批单；账单不存在、账单状态不允许、已有待审批单时返回 null / 抛 IllegalArgumentException
     */
    FreightApproval apply(Long billId, String note, Long operator);

    /**
     * 审批（通过 / 驳回）。
     *
     * @param approvalId   审批单id
     * @param pass         true=通过，false=驳回
     * @param rejectReason 驳回理由枚举名（仅驳回时必填，白名单）
     * @param note         审批意见（可空，最多 200 字）
     * @param operator     审批人（登录人）
     * @return 是否成功；状态非法、理由不合法时返回 false
     */
    boolean audit(Long approvalId, boolean pass, String rejectReason, String note, Long operator);

    /**
     * 申请人撤回自己的待审批申请。
     *
     * @param approvalId 审批单id
     * @param operator   操作人（必须与申请人一致）
     * @return 是否成功
     */
    boolean withdraw(Long approvalId, Long operator);

    /**
     * 某账单的全部审批留痕（新→旧）。
     */
    List<FreightApproval> listByBill(Long billId);

    /**
     * 审批留痕导出（最多 {@code limit} 行），按账单id可选过滤。
     */
    List<FreightApproval> exportRows(Long billId, int limit);
}
