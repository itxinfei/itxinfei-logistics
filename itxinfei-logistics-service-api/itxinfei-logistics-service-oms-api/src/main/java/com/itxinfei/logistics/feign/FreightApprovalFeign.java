package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.fallback.FreightApprovalFeignFallback;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 客户运费审批（POD-08 FR-104）内部 Feign，对接 itxinfei-logistics-oms /freight-approval。
 *
 * <p>《79》卡 H-4：申请 → 审核 → 审批留痕，全链留痕可导出。
 * 🔴 D-27：审批通过 ≠ 打款，本 Feign 不涉及任何支付接口。</p>
 */
@FeignClient(value = "itxinfei-logistics-oms", fallback = FreightApprovalFeignFallback.class, path = "/freight-approval")
@Hidden
public interface FreightApprovalFeign {

    /** 某账单的审批留痕（含 hasPending 标记，前端据此切换"申请/撤回"按钮） */
    @GetMapping("/bill/{billId}")
    Result listByBill(@PathVariable("billId") Long billId);

    /** 提交付款审批申请（同一账单仅允许一张待审批单） */
    @PostMapping("/bill/{billId}/apply")
    Result apply(@PathVariable("billId") Long billId,
                 @RequestParam(value = "note", required = false) String note);

    /** 审批：pass=true 通过；pass=false 驳回（rejectReason 走枚举白名单） */
    @PutMapping("/{id}/audit")
    Result audit(@PathVariable("id") Long id,
                 @RequestParam("pass") boolean pass,
                 @RequestParam(value = "rejectReason", required = false) String rejectReason,
                 @RequestParam(value = "note", required = false) String note);

    /** 撤回自己的待审批申请 */
    @PutMapping("/{id}/withdraw")
    Result withdraw(@PathVariable("id") Long id);

    /** 审批留痕导出（行数据，CSV 由前端组装） */
    @GetMapping("/export")
    Result export(@RequestParam(value = "billId", required = false) Long billId,
                  @RequestParam(value = "limit", required = false) Integer limit);
}
