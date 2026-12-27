package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.component.OrderAccess;
import com.itxinfei.logistics.feign.waybill.WaybillFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 客户端电子面单（A-5 /《104》§4.2）—— 转发 itxinfei-logistics-base，
 * 网关前缀 {@code /api/web-customer}（对外 {@code /api/web-customer/waybill/{orderId}}）。
 *
 * <p>越权收口：统一走 {@link OrderAccess#requireOwned(String)}（订单.member_id == 当前会员），
 * 非本人订单 403、订单不存在 400；面单内容本身已按 PI-01 脱敏。</p>
 */
@RestController
@RequestMapping("waybill")
@RequiredArgsConstructor
@Tag(name = "电子面单（客户端）")
public class CustomerWaybillController {

    private final OrderAccess orderAccess;
    private final WaybillFeign waybillFeign;

    @Operation(summary = "查看本人订单的电子面单（脱敏 HTML）")
    @GetMapping("/{orderId}")
    public Result detail(@PathVariable("orderId") String orderId) {
        // 归属校验唯一入口：拒绝时抛 OrderAccessException，由 advice 统一转 Result
        orderAccess.requireOwned(orderId);
        Long id;
        try {
            id = Long.valueOf(orderId.trim());
        } catch (NumberFormatException e) {
            return Result.error(400, "订单ID格式不正确");
        }
        return waybillFeign.byOrderId(id);
    }
}
