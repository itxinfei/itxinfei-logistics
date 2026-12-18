package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.PayablePaymentFeign;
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
 * 管理端应付付款单（FEAT-015）—— 薄转发至 itxinfei-logistics-oms。
 *
 * <p>网关前缀 {@code /api/manager/payable-payment}。申请与批准分离授权
 * （{@code finance:payable-payment:apply|approve}），打款登记单独收口；
 * 审批通过≠打款，打款为线下对公转账的登记留痕（D-27 不接支付通道）。</p>
 */
@RestController
@RequestMapping("payable-payment")
@RequiredArgsConstructor
@Tag(name = "应付付款单")
public class ManagerPayablePaymentController {

    private final PayablePaymentFeign paymentFeign;

    @Operation(summary = "申请付款（防重复：同账单只允许一张未作废单）")
    @PostMapping("/apply")
    @SaCheckPermission("finance:payable-payment:apply")
    public Result apply(@RequestParam("billId") Long billId) {
        return paymentFeign.apply(billId);
    }

    @Operation(summary = "批准付款（0→1）")
    @PostMapping("/{id}/approve")
    @SaCheckPermission("finance:payable-payment:approve")
    public Result approve(@PathVariable("id") Long id) {
        return paymentFeign.approve(id);
    }

    @Operation(summary = "线下打款登记（1→2，需填银行回单号）")
    @PostMapping("/{id}/pay")
    @SaCheckPermission("finance:payable-payment:pay")
    public Result pay(@PathVariable("id") Long id,
                      @RequestParam("payVoucher") String payVoucher) {
        return paymentFeign.pay(id, payVoucher);
    }

    @Operation(summary = "作废付款单（0/1→3，已支付不可作废）")
    @PostMapping("/{id}/cancel")
    @SaCheckPermission("finance:payable-payment:cancel")
    public Result cancel(@PathVariable("id") Long id) {
        return paymentFeign.cancel(id);
    }

    @Operation(summary = "付款单分页列表")
    @GetMapping("/page")
    @SaCheckPermission("finance:payable-payment:page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "paymentNo", required = false) String paymentNo,
                       @RequestParam(value = "carrierId", required = false) Long carrierId,
                       @RequestParam(value = "billId", required = false) Long billId,
                       @RequestParam(value = "status", required = false) Integer status) {
        return paymentFeign.page(page, pageSize, paymentNo, carrierId, billId, status);
    }
}
