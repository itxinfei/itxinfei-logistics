package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.PayFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理端退款（PAY-03）—— 薄转发至 itxinfei-logistics-oms {@code /pay/refund/{orderId}}，
 * 网关前缀 {@code /api/manager/pay-manager}。
 *
 * <p>为什么必须经 BFF 而不是前端直连 oms：oms 的 {@code PayController#refund} 只做
 * {@code RequestContext.getUserId()} 非空兜底，没有角色鉴权；网关到 oms 又只对支付回调开了路由。
 * 由本 BFF 用 {@code @SaCheckPermission} 做权限码校验后转发，是唯一带授权口径的入口。</p>
 *
 * <p>退款语义在 oms 侧：仅「已支付」的支付单可退，PAID→REFUNDING→渠道原路退回→REFUNDED，
 * 并发抢占、失败回滚重试都在 oms 事务里，BFF 不做二次校验、不缓存结果。</p>
 *
 * <p>权限码 {@code order:refund}（sys_menu 挂在订单管理 210 下）。</p>
 *
 * <p>⚠️ <b>挂起期口径</b>（D-65 + Q-X46）：真实支付通道挂起期间，业务侧一律走
 * {@link ManagerPayRefundController}（{@code /api/manager/pay-refund/**}）的两级审批登记态，
 * 本端点保留给真实通道解冻后的渠道原路退回，不要在登记态流程里复用。</p>
 */
@RestController
@RequestMapping("pay-manager")
@RequiredArgsConstructor
@Tag(name = "订单退款(PAY-03)")
public class ManagerPayController {

    private final PayFeign payFeign;

    @Operation(summary = "退款（按支付渠道原路退回，仅已支付单可退）")
    @PostMapping("/refund/{orderId}")
    @SaCheckPermission("order:refund")
    public Result refund(@PathVariable("orderId") String orderId) {
        return payFeign.refund(orderId);
    }
}
