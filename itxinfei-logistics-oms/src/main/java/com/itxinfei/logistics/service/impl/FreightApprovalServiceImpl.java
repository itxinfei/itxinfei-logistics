package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.itxinfei.logistics.entity.FreightApproval;
import com.itxinfei.logistics.entity.FreightApprovalRejectReason;
import com.itxinfei.logistics.entity.FreightBill;
import com.itxinfei.logistics.mapper.FreightApprovalMapper;
import com.itxinfei.logistics.service.IFreightApprovalService;
import com.itxinfei.logistics.service.IFreightBillService;
import com.itxinfei.logistics.state.StateTransitionValidator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 客户运费审批单 Service 实现（《79》卡 H-4 / POD-08 FR-104）
 *
 * <p>实现要点：
 * <ol>
 *   <li><b>状态只看状态机</b>：合法流转一律问 {@link StateTransitionValidator#validateFreightApprovalTransition}，
 *       本类不写白名单（DoD 要求"状态机走 StateTransitionValidator"）。</li>
 *   <li><b>并发安全用条件更新</b>：审批/撤回都带 {@code status=待审批} 条件，影响行数 0 即视为已被并发处理，
 *       避免两人同时点"通过"和"驳回"都成功。</li>
 *   <li><b>同一账单只许一张待审批单</b>：先查再插，同时靠唯一索引 {@code uk_bill_pending} 兜住并发，
 *       撞索引按幂等拒绝处理（不抛给前端 500）。</li>
 *   <li><b>🔴 通过不触发支付</b>（D-27）：本类没有任何支付/结算调用，只在账单上留痕。</li>
 * </ol>
 * </p>
 */
@Slf4j
@Service
public class FreightApprovalServiceImpl extends ServiceImpl<FreightApprovalMapper, FreightApproval>
        implements IFreightApprovalService {

    /** 申请说明/审批意见最大长度（与页面 200 字限制一致，防超列） */
    private static final int NOTE_MAX_LENGTH = 200;

    /** 导出上限（与卡 F 司机绩效导出同口径，防一次拉全表） */
    private static final int EXPORT_MAX_ROWS = 1000;

    @Autowired
    private IFreightBillService freightBillService;

    @Autowired
    private StateTransitionValidator stateTransitionValidator;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public FreightApproval apply(Long billId, String note, Long operator) {
        FreightBill bill = billId == null ? null : freightBillService.getById(billId);
        if (bill == null) {
            throw new IllegalArgumentException("账单不存在");
        }
        Integer billStatus = bill.getStatus();
        // 只允许"待确认/已确认"的账单发起付款申请：
        // 已核销=已结清无需再批，已作废=数据作废，争议中=金额未定，都不该进入审批
        if (billStatus == null || (billStatus != FreightBill.STATUS_PENDING && billStatus != FreightBill.STATUS_CONFIRMED)) {
            throw new IllegalArgumentException("仅待确认/已确认的账单可申请付款审批，当前状态：" + billStatus);
        }
        if (note != null && note.length() > NOTE_MAX_LENGTH) {
            throw new IllegalArgumentException("申请说明不能超过" + NOTE_MAX_LENGTH + "字");
        }
        boolean hasPending = lambdaQuery()
                .eq(FreightApproval::getBillId, billId)
                .eq(FreightApproval::getStatus, FreightApproval.STATUS_SUBMITTED)
                .exists();
        if (hasPending) {
            log.info("[运费审批] 账单已有待审批单，拒绝重复申请: billId={}", billId);
            return null;
        }

        LocalDateTime now = LocalDateTime.now();
        FreightApproval approval = new FreightApproval();
        approval.setBillId(billId);
        approval.setBillNo(bill.getBillNo());
        approval.setCustomerId(bill.getCustomerId());
        approval.setApplyAmount(bill.getTotalAmount());
        approval.setStatus(FreightApproval.STATUS_SUBMITTED);
        approval.setApplyNote(note);
        approval.setApplyBy(operator);
        approval.setApplyTime(now);
        approval.setCreateBy(operator);
        approval.setCreateTime(now);
        approval.setUpdateBy(operator);
        approval.setUpdateTime(now);
        try {
            save(approval);
        } catch (DuplicateKeyException e) {
            // 并发下另一笔申请抢先落库：唯一索引 uk_bill_pending 兜住，按幂等拒绝
            log.info("[运费审批] 并发重复申请被唯一索引拦下: billId={}", billId);
            return null;
        }
        log.info("[运费审批] 申请已提交: approvalId={}, billNo={}, amount={}, applyBy={}",
                approval.getId(), bill.getBillNo(), bill.getTotalAmount(), operator);
        return approval;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean audit(Long approvalId, boolean pass, String rejectReason, String note, Long operator) {
        FreightApproval approval = approvalId == null ? null : getById(approvalId);
        if (approval == null) {
            return false;
        }
        int target = pass ? FreightApproval.STATUS_APPROVED : FreightApproval.STATUS_REJECTED;
        if (!stateTransitionValidator.validateFreightApprovalTransition(approval.getStatus(), target)) {
            return false;
        }
        FreightApprovalRejectReason reason = null;
        if (!pass) {
            // 驳回理由白名单：非法/缺失都直接拒，避免台账里出现自由文本
            reason = FreightApprovalRejectReason.parse(rejectReason);
            if (reason == null) {
                log.warn("[运费审批] 驳回理由非法或缺失: approvalId={}, reason={}", approvalId, rejectReason);
                return false;
            }
        }
        if (note != null && note.length() > NOTE_MAX_LENGTH) {
            return false;
        }

        LocalDateTime now = LocalDateTime.now();
        boolean updated = lambdaUpdate()
                .eq(FreightApproval::getId, approvalId)
                .eq(FreightApproval::getStatus, FreightApproval.STATUS_SUBMITTED)
                .set(FreightApproval::getStatus, target)
                .set(FreightApproval::getAuditBy, operator)
                .set(FreightApproval::getAuditTime, now)
                .set(FreightApproval::getAuditNote, note)
                .set(FreightApproval::getRejectReason, reason == null ? null : reason.name())
                .set(FreightApproval::getUpdateBy, operator)
                .set(FreightApproval::getUpdateTime, now)
                .update();
        if (!updated) {
            log.warn("[运费审批] 审批未命中（可能已被并发处理）: approvalId={}", approvalId);
            return false;
        }
        // D-27：这里只落审批结果与留痕，不调用结算/支付；打款由 POD-05 结算流程人工发起
        log.info("[运费审批] 审批完成: approvalId={}, billNo={}, result={}, reason={}, auditBy={}",
                approvalId, approval.getBillNo(), pass ? "通过" : "驳回",
                reason == null ? "-" : reason.name(), operator);
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean withdraw(Long approvalId, Long operator) {
        FreightApproval approval = approvalId == null ? null : getById(approvalId);
        if (approval == null) {
            return false;
        }
        // 只能撤回自己提交的申请，避免互相撤单
        if (approval.getApplyBy() == null || operator == null || !approval.getApplyBy().equals(operator)) {
            log.warn("[运费审批] 撤回被拒：非申请人本人: approvalId={}, operator={}", approvalId, operator);
            return false;
        }
        if (!stateTransitionValidator.validateFreightApprovalTransition(
                approval.getStatus(), FreightApproval.STATUS_WITHDRAWN)) {
            return false;
        }
        LocalDateTime now = LocalDateTime.now();
        boolean updated = lambdaUpdate()
                .eq(FreightApproval::getId, approvalId)
                .eq(FreightApproval::getStatus, FreightApproval.STATUS_SUBMITTED)
                .set(FreightApproval::getStatus, FreightApproval.STATUS_WITHDRAWN)
                .set(FreightApproval::getAuditBy, operator)
                .set(FreightApproval::getAuditTime, now)
                .set(FreightApproval::getUpdateBy, operator)
                .set(FreightApproval::getUpdateTime, now)
                .update();
        log.info("[运费审批] 撤回{}: approvalId={}, operator={}", updated ? "成功" : "未命中", approvalId, operator);
        return updated;
    }

    @Override
    public List<FreightApproval> listByBill(Long billId) {
        if (billId == null) {
            return List.of();
        }
        return lambdaQuery()
                .eq(FreightApproval::getBillId, billId)
                .orderByDesc(FreightApproval::getCreateTime)
                .orderByDesc(FreightApproval::getId)
                .list();
    }

    @Override
    public List<FreightApproval> exportRows(Long billId, int limit) {
        int size = limit <= 0 ? EXPORT_MAX_ROWS : Math.min(limit, EXPORT_MAX_ROWS);
        return lambdaQuery()
                .eq(billId != null, FreightApproval::getBillId, billId)
                .orderByDesc(FreightApproval::getCreateTime)
                .orderByDesc(FreightApproval::getId)
                .last("LIMIT " + size)
                .list();
    }
}
