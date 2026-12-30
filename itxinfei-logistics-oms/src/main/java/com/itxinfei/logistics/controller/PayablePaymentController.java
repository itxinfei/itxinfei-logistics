package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.IdConverter;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.service.IPayablePaymentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 应付付款单内部接口（FEAT-015）
 *
 * <p>数据/服务层，网关无 /api/oms 路由；对外由 web-manager 聚合
 * {@code /api/manager/payable-payment/*} 暴露。审批通过≠打款，打款为线下登记留痕（D-27）。</p>
 */
@Slf4j
@RestController
@RequestMapping("payable-payment")
@Tag(name = "应付付款单")
public class PayablePaymentController {

    @Autowired
    private IPayablePaymentService paymentService;

    private Long currentOperator() {
        String userId = RequestContext.getUserId();
        return StringUtils.isBlank(userId) ? null : IdConverter.toLong(userId);
    }

    private Result denyIfNoIdentity() {
        if (StringUtils.isBlank(RequestContext.getUserId())) {
            return Result.error(401, "未登录或身份信息缺失");
        }
        return null;
    }

    @Operation(summary = "申请付款（0待审批，防重复：同账单只允许一张未作废单）")
    @PostMapping("/apply")
    public Result apply(@RequestParam("billId") Long billId) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            return Result.ok().put("data", paymentService.apply(billId, currentOperator()));
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        } catch (com.itxinfei.logistics.common.exception.XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "批准付款（0→1）")
    @PostMapping("/{id}/approve")
    public Result approve(@PathVariable("id") Long id) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        boolean ok = paymentService.approve(id, currentOperator());
        return ok ? Result.ok() : Result.error(400, "批准失败：付款单不存在或状态非待审批");
    }

    @Operation(summary = "线下打款登记（1→2，需填银行回单号）")
    @PostMapping("/{id}/pay")
    public Result pay(@PathVariable("id") Long id,
                      @RequestParam("payVoucher") String payVoucher) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            boolean ok = paymentService.pay(id, payVoucher, currentOperator());
            return ok ? Result.ok() : Result.error(400, "打款登记失败");
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }

    @Operation(summary = "作废付款单（0/1→3，已支付不可作废）")
    @PostMapping("/{id}/cancel")
    public Result cancel(@PathVariable("id") Long id) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        boolean ok = paymentService.cancel(id, currentOperator());
        return ok ? Result.ok() : Result.error(400, "作废失败：付款单不存在或状态不允许作废");
    }

    @Operation(summary = "付款单分页")
    @GetMapping("/page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "paymentNo", required = false) String paymentNo,
                       @RequestParam(value = "carrierId", required = false) Long carrierId,
                       @RequestParam(value = "billId", required = false) Long billId,
                       @RequestParam(value = "status", required = false) Integer status) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        return Result.ok().put("data",
                paymentService.page(page, pageSize, paymentNo, carrierId, billId, status));
    }
}
