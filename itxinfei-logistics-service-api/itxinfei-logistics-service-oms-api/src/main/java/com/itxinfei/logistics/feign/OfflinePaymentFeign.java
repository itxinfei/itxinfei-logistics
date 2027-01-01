package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.fallback.OfflinePaymentFeignFallback;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.Map;

/**
 * 对公到账登记与核销内部 Feign（C18-POD-09），对接 itxinfei-logistics-oms /offline-payment。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-26
 */
@FeignClient(value = "itxinfei-logistics-oms", fallback = OfflinePaymentFeignFallback.class, path = "/offline-payment")
@Hidden
public interface OfflinePaymentFeign {

    @PostMapping("/submit")
    Result submit(@RequestBody Map<String, Object> body);

    @GetMapping("/settlement-options")
    Result settlementOptions();

    @GetMapping("/page")
    Result page(@RequestParam(value = "page", required = false) Integer page,
                @RequestParam(value = "pageSize", required = false) Integer pageSize,
                @RequestParam(value = "status", required = false) Integer status,
                @RequestParam(value = "settlementOrderId", required = false) Long settlementOrderId,
                @RequestParam(value = "keyword", required = false) String keyword);

    @PostMapping("/{id}/bind")
    Result bind(@PathVariable("id") Long id, @RequestBody Map<String, Object> body);

    @PostMapping("/{id}/confirm")
    Result confirm(@PathVariable("id") Long id, @RequestBody(required = false) Map<String, Object> body);

    @PostMapping("/{id}/dispute")
    Result dispute(@PathVariable("id") Long id, @RequestBody Map<String, Object> body);
}
