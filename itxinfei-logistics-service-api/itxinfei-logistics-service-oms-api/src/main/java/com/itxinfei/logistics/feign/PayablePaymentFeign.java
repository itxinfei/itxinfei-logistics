package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.fallback.PayablePaymentFeignFallback;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 应付付款单 Feign（FEAT-015）
 *
 * <p>调用方：web-manager 薄转发管理端付款页请求。审批通过≠打款，打款为线下登记留痕（D-27）。</p>
 */
@FeignClient(value = "itxinfei-logistics-oms", fallback = PayablePaymentFeignFallback.class, path = "/payable-payment")
@Hidden
public interface PayablePaymentFeign {

    /** 申请付款（防重复：同账单只允许一张未作废单） */
    @PostMapping("/apply")
    Result apply(@RequestParam("billId") Long billId);

    /** 批准付款（0→1） */
    @PostMapping("/{id}/approve")
    Result approve(@PathVariable("id") Long id);

    /** 线下打款登记（1→2，需填银行回单号） */
    @PostMapping("/{id}/pay")
    Result pay(@PathVariable("id") Long id,
               @RequestParam("payVoucher") String payVoucher);

    /** 作废付款单（0/1→3） */
    @PostMapping("/{id}/cancel")
    Result cancel(@PathVariable("id") Long id);

    /** 付款单分页 */
    @GetMapping("/page")
    Result page(@RequestParam(value = "page", required = false) Integer page,
                @RequestParam(value = "pageSize", required = false) Integer pageSize,
                @RequestParam(value = "paymentNo", required = false) String paymentNo,
                @RequestParam(value = "carrierId", required = false) Long carrierId,
                @RequestParam(value = "billId", required = false) Long billId,
                @RequestParam(value = "status", required = false) Integer status);
}
