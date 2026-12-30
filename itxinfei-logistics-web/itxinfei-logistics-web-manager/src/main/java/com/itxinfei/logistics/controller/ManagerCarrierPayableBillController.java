package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.CarrierPayableBillFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理端承运商对账单（FEAT-015）—— 薄转发至 itxinfei-logistics-oms。
 *
 * <p>网关前缀 {@code /api/manager/payable-bill}。权限码独立成组
 * {@code finance:payable-bill:*}（对账单是付款前置凭据，查看/生成与调整分开授权）。</p>
 */
@RestController
@RequestMapping("payable-bill")
@RequiredArgsConstructor
@Tag(name = "承运商对账单")
public class ManagerCarrierPayableBillController {

    private final CarrierPayableBillFeign billFeign;

    @Operation(summary = "生成对账单（按承运商+账期归集，幂等）")
    @PostMapping("/generate")
    @SaCheckPermission("finance:payable-bill:generate")
    public Result generate(@RequestParam("carrierId") Long carrierId,
                           @RequestParam(value = "month", required = false) String month) {
        return billFeign.generate(carrierId, month);
    }

    @Operation(summary = "对账单分页列表")
    @GetMapping("/page")
    @SaCheckPermission("finance:payable-bill:page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "billNo", required = false) String billNo,
                       @RequestParam(value = "carrierId", required = false) Long carrierId,
                       @RequestParam(value = "status", required = false) Integer status) {
        return billFeign.page(page, pageSize, billNo, carrierId, status);
    }

    @Operation(summary = "对账单详情（含归集应付行与差异行）")
    @GetMapping("/{id}/detail")
    @SaCheckPermission("finance:payable-bill:page")
    public Result detail(@PathVariable("id") Long id) {
        return billFeign.detail(id);
    }

    @Operation(summary = "确认对账单（0→1）")
    @PostMapping("/{id}/confirm")
    @SaCheckPermission("finance:payable-bill:confirm")
    public Result confirm(@PathVariable("id") Long id,
                          @RequestParam(value = "remark", required = false) String remark) {
        return billFeign.confirm(id, remark);
    }

    @Operation(summary = "追加差异行并重算总额（仅待确认态）")
    @PostMapping("/{id}/diff")
    @SaCheckPermission("finance:payable-bill:diff")
    public Result addDiff(@PathVariable("id") Long id,
                          @RequestParam(value = "payableId", required = false) Long payableId,
                          @RequestParam("amount") String amount,
                          @RequestParam(value = "reason", required = false) String reason,
                          @RequestParam(value = "remark", required = false) String remark) {
        return billFeign.addDiff(id, payableId, amount, reason, remark);
    }

    @Operation(summary = "删除差异行并重算总额（仅待确认态）")
    @PostMapping("/diff/remove")
    @SaCheckPermission("finance:payable-bill:diff")
    public Result removeDiff(@RequestParam("diffId") Long diffId) {
        return billFeign.removeDiff(diffId);
    }

    /**
     * 月结锁定（《139》D-71②）：已确认对账单置为「已关账」，其后差异行增删与付款申请一律拒绝。
     * 权限码 finance:payable-bill:lock，只授财务/主管。
     */
    @Operation(summary = "月结锁定（→已关账）")
    @PostMapping("/{id}/lock")
    @SaCheckPermission("finance:payable-bill:lock")
    public Result lock(@PathVariable("id") Long id) {
        return billFeign.lock(id);
    }

    /** 反锁：解除月结锁定，原因必填并留痕（与锁定同权限码）。 */
    @Operation(summary = "反锁（解除月结锁定，原因必填）")
    @PostMapping("/{id}/unlock")
    @SaCheckPermission("finance:payable-bill:lock")
    public Result unlock(@PathVariable("id") Long id,
                         @RequestParam(value = "reason", required = false) String reason) {
        return billFeign.unlock(id, reason);
    }
}
