package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.fallback.CostExpenseFeignFallback;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.Map;

/**
 * 成本票据采集与审核归集内部 Feign（C23，《133》AC-6），对接 itxinfei-logistics-oms /cost-expense。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-27
 */
@FeignClient(value = "itxinfei-logistics-oms", fallback = CostExpenseFeignFallback.class, path = "/cost-expense")
@Hidden
public interface CostExpenseFeign {

    @GetMapping("/page")
    Result page(@RequestParam(value = "page", required = false) Integer page,
                @RequestParam(value = "pageSize", required = false) Integer pageSize,
                @RequestParam(value = "status", required = false) String status,
                @RequestParam(value = "costType", required = false) String costType,
                @RequestParam(value = "collectStatus", required = false) String collectStatus,
                @RequestParam(value = "plateNo", required = false) String plateNo,
                @RequestParam(value = "keyword", required = false) String keyword,
                @RequestParam(value = "beginTime", required = false) String beginTime,
                @RequestParam(value = "endTime", required = false) String endTime);

    @PostMapping("/submit")
    Result submit(@RequestBody Map<String, Object> body);

    @PostMapping("/import")
    Result importRows(@RequestBody Map<String, Object> body);

    @PostMapping("/{id}/approve")
    Result approve(@PathVariable("id") Long id, @RequestBody(required = false) Map<String, Object> body);

    @PostMapping("/{id}/reject")
    Result reject(@PathVariable("id") Long id, @RequestBody(required = false) Map<String, Object> body);

    @PostMapping("/{id}/link-task")
    Result linkTask(@PathVariable("id") Long id, @RequestBody Map<String, Object> body);
}
