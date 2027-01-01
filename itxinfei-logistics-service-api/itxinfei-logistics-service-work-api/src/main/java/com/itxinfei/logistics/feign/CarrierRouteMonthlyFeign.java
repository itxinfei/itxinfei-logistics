package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.DTO.CarrierRouteMonthlySaveDTO;
import com.itxinfei.logistics.feign.fallback.CarrierRouteMonthlyFeignFallback;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 承运商固定路线包月内部 Feign（FTL-02），对接 itxinfei-logistics-work /carrier-route-monthly。
 *
 * <p>管理端 BFF 通过本接口完成「协议维护 → 月度试算 → 出账 → 确认 / 结算 / 作废」。
 * 所有端点统一返回 {@link Result}，data 在 {@code Result.data} 里。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@FeignClient(value = "itxinfei-logistics-work", fallback = CarrierRouteMonthlyFeignFallback.class,
        path = "/carrier-route-monthly")
@Hidden
public interface CarrierRouteMonthlyFeign {

    @GetMapping
    Result pageMonthly(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "carrierId", required = false) Long carrierId,
                       @RequestParam(value = "transportLineId", required = false) Long transportLineId,
                       @RequestParam(value = "status", required = false) Integer status,
                       @RequestParam(value = "keyword", required = false) String keyword);

    @PostMapping("/save")
    Result saveMonthly(@RequestBody CarrierRouteMonthlySaveDTO form);

    @PostMapping("/{id}/terminate")
    Result terminate(@PathVariable("id") Long id,
                     @RequestParam(value = "reason", required = false) String reason);

    @GetMapping("/{monthlyId}/bill-preview")
    Result previewBill(@PathVariable("monthlyId") Long monthlyId,
                       @RequestParam(value = "billingMonth", required = false) String billingMonth);

    @PostMapping("/{monthlyId}/bill")
    Result generateBill(@PathVariable("monthlyId") Long monthlyId,
                        @RequestParam(value = "billingMonth", required = false) String billingMonth);

    @GetMapping("/bill/page")
    Result pageBill(@RequestParam(value = "page", required = false) Integer page,
                    @RequestParam(value = "pageSize", required = false) Integer pageSize,
                    @RequestParam(value = "monthlyId", required = false) Long monthlyId,
                    @RequestParam(value = "carrierId", required = false) Long carrierId,
                    @RequestParam(value = "billingMonth", required = false) String billingMonth,
                    @RequestParam(value = "status", required = false) Integer status);

    @GetMapping("/bill/{billId}")
    Result billDetail(@PathVariable("billId") Long billId);

    @PostMapping("/bill/{billId}/confirm")
    Result confirmBill(@PathVariable("billId") Long billId);

    @PostMapping("/bill/{billId}/settle")
    Result settleBill(@PathVariable("billId") Long billId);

    @PostMapping("/bill/{billId}/void")
    Result voidBill(@PathVariable("billId") Long billId,
                    @RequestParam(value = "reason", required = false) String reason);
}
