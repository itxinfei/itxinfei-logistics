package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.FreightApprovalFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理端运费审批（POD-08 FR-104）—— 薄转发至 itxinfei-logistics-oms，
 * 网关前缀 {@code /api/manager/freight-approval}（《79》卡 H-4）。
 *
 * <p>权限码三枚，禁用通配符（Sa-Token 通配只对持通配权限用户生效，普通角色会被误拦 403）：
 * <ul>
 *   <li>{@code finance:freight-bill:approval-apply}：财务经办提交/撤回申请（角色 7 FINANCE）</li>
 *   <li>{@code finance:freight-bill:approval-audit}：审批（仅 ADMIN，与作废账单同口径"上级确认"）</li>
 *   <li>{@code finance:freight-bill:approval-export}：留痕导出（角色 1/7）</li>
 * </ul>
 * 只读留痕复用 {@code finance:freight-bill:detail}（进得了对账抽屉就能看留痕）。</p>
 *
 * <p>🔴 D-27：审批通过只做内部记账与留痕，<b>不打款</b>；打款仍走 POD-05 结算 + 支付渠道（支付侧挂起）。</p>
 */
@RestController
@RequestMapping("freight-approval")
@RequiredArgsConstructor
@Tag(name = "运费审批(POD-08)")
public class ManagerFreightApprovalController {

    private final FreightApprovalFeign freightApprovalFeign;

    @Operation(summary = "某账单的审批留痕（含是否有待审批单）")
    @GetMapping("/bill/{billId}")
    @SaCheckPermission("finance:freight-bill:detail")
    public Result listByBill(@PathVariable("billId") Long billId) {
        return freightApprovalFeign.listByBill(billId);
    }

    @Operation(summary = "提交付款审批申请（同一账单仅一张待审批单）")
    @PostMapping("/bill/{billId}/apply")
    @SaCheckPermission("finance:freight-bill:approval-apply")
    public Result apply(@PathVariable("billId") Long billId,
                        @RequestParam(value = "note", required = false) String note) {
        return freightApprovalFeign.apply(billId, note);
    }

    @Operation(summary = "审批（通过/驳回；通过≠打款）")
    @PutMapping("/{id}/audit")
    @SaCheckPermission("finance:freight-bill:approval-audit")
    public Result audit(@PathVariable("id") Long id,
                        @RequestParam("pass") boolean pass,
                        @RequestParam(value = "rejectReason", required = false) String rejectReason,
                        @RequestParam(value = "note", required = false) String note) {
        return freightApprovalFeign.audit(id, pass, rejectReason, note);
    }

    @Operation(summary = "撤回自己的待审批申请")
    @PutMapping("/{id}/withdraw")
    @SaCheckPermission("finance:freight-bill:approval-apply")
    public Result withdraw(@PathVariable("id") Long id) {
        return freightApprovalFeign.withdraw(id);
    }

    @Operation(summary = "审批留痕导出（行数据，CSV 前端组装）")
    @GetMapping("/export")
    @SaCheckPermission("finance:freight-bill:approval-export")
    public Result export(@RequestParam(value = "billId", required = false) Long billId,
                         @RequestParam(value = "limit", required = false) Integer limit) {
        return freightApprovalFeign.export(billId, limit);
    }
}
