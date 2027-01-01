package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.fallback.OrderExceptionFeignFallback;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 订单异常（ORD-04）内部 Feign，对接 itxinfei-logistics-oms /order-exception。
 */
@FeignClient(value = "itxinfei-logistics-oms", fallback = OrderExceptionFeignFallback.class, path = "/order-exception")
@Hidden
public interface OrderExceptionFeign {

    @PostMapping("/register")
    Result register(@RequestParam("orderId") Long orderId,
                    @RequestParam("exceptionType") Integer exceptionType,
                    @RequestParam("description") String description);

    @PostMapping("/{id}/handle")
    Result handle(@PathVariable("id") Long id,
                  @RequestParam("handleResult") String handleResult);

    @GetMapping("/page")
    Result page(@RequestParam(value = "page", required = false) Integer page,
                @RequestParam(value = "pageSize", required = false) Integer pageSize,
                @RequestParam(value = "orderId", required = false) Long orderId,
                @RequestParam(value = "exceptionType", required = false) Integer exceptionType,
                @RequestParam(value = "handleStatus", required = false) Integer handleStatus);

    /** ORD-04：查询订单当前状态与允许流转的目标状态 */
    @GetMapping("/order/{orderId}/allowed-transitions")
    Result allowedTransitions(@PathVariable("orderId") Long orderId);

    /** ORD-04：人工干预流转（状态机校验 + 原状态→目标状态/原因/操作人留痕） */
    @PostMapping("/{id}/intervene")
    Result intervene(@PathVariable("id") Long id,
                     @RequestParam("targetStatus") Integer targetStatus,
                     @RequestParam("reason") String reason);
}
