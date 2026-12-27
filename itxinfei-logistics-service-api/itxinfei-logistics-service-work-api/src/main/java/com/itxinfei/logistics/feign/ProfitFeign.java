package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.fallback.ProfitFeignFallback;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.Map;

/**
 * 利润查询内部 Feign（P0-6d/FIN-4），对接 itxinfei-logistics-work /profit。
 *
 * <p>C26（《96》§SPEC-4）新增 /allocation/** 按趟重算/查询与 /share-config 配置透传。</p>
 */
@FeignClient(value = "itxinfei-logistics-work", fallback = ProfitFeignFallback.class, path = "/profit")
@Hidden
public interface ProfitFeign {

    @GetMapping("/task/{taskId}")
    Result taskProfit(@PathVariable("taskId") Long taskId);

    @GetMapping("/order/{orderId}")
    Result orderProfit(@PathVariable("orderId") Long orderId);

    @GetMapping("/summary")
    Result summary();

    @GetMapping("/ranking")
    Result ranking();

    @PostMapping("/allocation/task/{taskId}")
    Result allocateTask(@PathVariable("taskId") Long taskId,
                        @RequestBody(required = false) Map<String, Object> body);

    @GetMapping("/allocation/task/{taskId}")
    Result listTaskAllocation(@PathVariable("taskId") Long taskId);

    @GetMapping("/allocation/order/{orderId}")
    Result listOrderAllocation(@PathVariable("orderId") Long orderId);

    @GetMapping("/share-config")
    Result listShareConfig(@RequestParam(value = "taskId", required = false) Long taskId);

    @PostMapping("/share-config")
    Result saveShareConfig(@RequestBody Map<String, Object> body);
}
