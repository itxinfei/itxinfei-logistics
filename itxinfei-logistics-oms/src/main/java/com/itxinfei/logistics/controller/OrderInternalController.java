package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.IdConverter;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.Order;
import com.itxinfei.logistics.service.IOrderPaymentGateService;
import com.itxinfei.logistics.service.IOrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 订单内部端点（BFF 专用，VLG-03）
 *
 * <p>供无数据源的 BFF（courier/customer）经 Feign 调用：{@code /order/internal/**} 不经网关暴露
 * （网关无此路由），入站凭证由调用方 Feign 出站拦截器注入 Same-Token（同 itxinfei-logistics-dispatch
 * InternalEventController 口径）。</p>
 *
 * <p>仅承载「跨模块写编排」中属于 oms 自己的那一笔写（自提点入库标记），不代理 work/其它域，
 * 与《12》「oms 只写订单」的模块边界一致。</p>
 */
@Slf4j
@RestController
@RequestMapping("/order/internal")
@Tag(name = "订单内部端点（BFF 专用）")
public class OrderInternalController {

    private final IOrderService orderService;
    private final IOrderPaymentGateService paymentGateService;

    public OrderInternalController(IOrderService orderService, IOrderPaymentGateService paymentGateService) {
        this.orderService = orderService;
        this.paymentGateService = paymentGateService;
    }

    /**
     * 入自提点标记：校验 delivery_mode=2 与状态∈{8,9} 后写 pickup_arrive_time / pickup_operator_id。
     * 订单状态不推进；幂等（重复调用返回成功）。
     */
    @Operation(summary = "入自提点标记（VLG-03 批2）")
    @PutMapping("/{id}/pickup/arrive")
    public Result pickupArrive(@PathVariable("id") String id, @RequestBody(required = false) Map<String, String> body) {
        String operatorId = body == null ? null : body.get("operatorId");
        if (operatorId == null || operatorId.isBlank()) {
            return Result.error(400, "操作员ID不能为空");
        }
        try {
            orderService.markPickupArrive(id, operatorId.trim());
            return Result.ok();
        } catch (XfException e) {
            log.warn("入自提点被拒 orderId={}, msg={}", id, e.getMessage());
            return Result.error(400, e.getMessage());
        } catch (Exception e) {
            log.error("入自提点失败 orderId={}", id, e);
            return Result.error(500, "入自提点失败");
        }
    }

    /**
     * 自取核销：已入库的自提件由客户确认取件，订单 9→10 并留痕；幂等。
     */
    @Operation(summary = "自取核销（VLG-03 批3）")
    @PutMapping("/{id}/pickup/verify")
    public Result pickupVerify(@PathVariable("id") String id, @RequestBody(required = false) Map<String, String> body) {
        String verifierId = body == null ? null : body.get("verifierId");
        if (verifierId == null || verifierId.isBlank()) {
            return Result.error(400, "核销人ID不能为空");
        }
        String pickupCode = body == null ? null : body.get("pickupCode");
        try {
            orderService.verifyPickupArrive(id, verifierId.trim(), pickupCode == null ? null : pickupCode.trim());
            return Result.ok();
        } catch (XfException e) {
            log.warn("自取核销被拒 orderId={}, msg={}", id, e.getMessage());
            return Result.error(400, e.getMessage());
        } catch (Exception e) {
            log.error("自取核销失败 orderId={}", id, e);
            return Result.error(500, "自取核销失败");
        }
    }

    /**
     * 结算方式快照（C2 签收跨服务补偿）：签收瞬间由 work 落库固化，后续不再重算。
     *
     * <p>口径与 C1 支付闸门一致：无会员=散客 PREPAID；有会员但无启用中的月结信用账户=PREPAID；
     * 月结账户启用=POSTPAID；查询异常=UNKNOWN（交由结算侧兜底）。只读，不写任何表。</p>
     */
    @Operation(summary = "结算方式快照（C2）")
    @GetMapping("/{id}/settlement-mode")
    public Result settlementMode(@PathVariable("id") String id) {
        Long orderId = IdConverter.toLong(id);
        if (orderId == null) {
            return Result.error(400, "订单ID不能为空");
        }
        Order order = orderService.getById(orderId);
        if (order == null) {
            return Result.error(400, "订单不存在");
        }
        return Result.ok().put("data", paymentGateService.resolveSettlementMode(order).name());
    }
}
