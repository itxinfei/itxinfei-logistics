package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.fallback.SubsidySettlementFeignFallback;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 补贴月结内部 Feign（111），对接 itxinfei-logistics-work /settlement/subsidy。
 * month 走 String（yyyy-MM），由 work 侧解析，缺省=上一自然月。
 */
@FeignClient(value = "itxinfei-logistics-work", fallback = SubsidySettlementFeignFallback.class,
        path = "/settlement/subsidy")
@Hidden
public interface SubsidySettlementFeign {

    @PostMapping("/calculate")
    Result calculate(@RequestParam(value = "month", required = false) String month);

    @PostMapping("/page")
    Result page(@RequestParam(value = "page", required = false) Integer page,
                @RequestParam(value = "pageSize", required = false) Integer pageSize,
                @RequestParam(value = "settleNo", required = false) String settleNo,
                @RequestParam(value = "orgId", required = false) Long orgId,
                @RequestParam(value = "ruleId", required = false) Long ruleId,
                @RequestParam(value = "status", required = false) Integer status,
                @RequestParam(value = "statMonth", required = false) String statMonth);

    @GetMapping("/{id}")
    Result detail(@PathVariable("id") Long id);

    @PostMapping("/{id}/approve")
    Result approve(@PathVariable("id") Long id,
                   @RequestParam(value = "auditRemark", required = false) String auditRemark);
}
