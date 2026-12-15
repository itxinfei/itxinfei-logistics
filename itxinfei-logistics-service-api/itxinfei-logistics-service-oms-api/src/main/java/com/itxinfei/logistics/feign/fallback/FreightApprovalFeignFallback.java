package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.FreightApprovalFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 客户运费审批 Feign 熔断降级（《79》卡 H-4）
 *
 * <p>降级只返回业务错误码，不吞异常语义：前端会看到"服务降级"，绝不会误以为审批成功
 * （审批通过涉及内部记账，静默成功比报错危险得多）。</p>
 */
@Slf4j
@Component
public class FreightApprovalFeignFallback implements FreightApprovalFeign {

    @Override
    public Result listByBill(Long billId) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: approvalListByBill(billId={})", billId);
        return Result.error("服务降级，审批留痕获取失败");
    }

    @Override
    public Result apply(Long billId, String note) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: approvalApply(billId={})", billId);
        return Result.error("服务降级，审批申请提交失败");
    }

    @Override
    public Result audit(Long id, boolean pass, String rejectReason, String note) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: approvalAudit(id={}, pass={}, reason={})", id, pass, rejectReason);
        return Result.error("服务降级，审批未提交");
    }

    @Override
    public Result withdraw(Long id) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: approvalWithdraw(id={})", id);
        return Result.error("服务降级，撤回失败");
    }

    @Override
    public Result export(Long billId, Integer limit) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: approvalExport(billId={}, limit={})", billId, limit);
        return Result.error("服务降级，审批留痕导出失败");
    }
}
