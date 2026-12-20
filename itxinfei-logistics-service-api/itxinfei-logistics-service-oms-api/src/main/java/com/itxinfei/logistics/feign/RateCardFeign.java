package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.fallback.RateCardFeignFallback;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.Map;

/**
 * 费率卡（FEAT-004）内部 Feign，对接 itxinfei-logistics-oms /rate-card。
 */
@FeignClient(value = "itxinfei-logistics-oms", fallback = RateCardFeignFallback.class, path = "/rate-card")
@Hidden
public interface RateCardFeign {

    @GetMapping("/page")
    Result page(@RequestParam(value = "page", required = false) Integer page,
                @RequestParam(value = "pageSize", required = false) Integer pageSize,
                @RequestParam(value = "keyword", required = false) String keyword,
                @RequestParam(value = "status", required = false) Integer status,
                @RequestParam(value = "receiverCityId", required = false) String receiverCityId);

    @GetMapping("/{id}")
    Result detail(@PathVariable("id") Long id);

    @PostMapping
    Result save(@RequestBody Map<String, Object> body);

    @PostMapping("/{id}/publish")
    Result publish(@PathVariable("id") Long id);

    @PostMapping("/{id}/disable")
    Result disable(@PathVariable("id") Long id);

    @PostMapping("/{id}/enable")
    Result enable(@PathVariable("id") Long id);
}
