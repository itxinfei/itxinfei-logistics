package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 客户价值报表内部 Feign（《79》卡 E ⑤ RPT-07），对接 itxinfei-logistics-oms /customer-credit。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-15
 */
@FeignClient(name = "itxinfei-logistics-oms", path = "/customer-credit")
@Hidden
public interface CustomerCreditFeign {

    /** 重新归集客户价值快照（覆盖式）。 */
    @PostMapping("/rebuild")
    Result rebuild(@RequestParam(value = "startDate", required = false) String startDate,
                   @RequestParam(value = "endDate", required = false) String endDate);

    /** 客户价值分页。 */
    @GetMapping("/page")
    Result page(@RequestParam(value = "page", required = false) Integer page,
                @RequestParam(value = "pageSize", required = false) Integer pageSize,
                @RequestParam(value = "level", required = false) Integer level);

    /** 单客户按月趋势。 */
    @GetMapping("/trend")
    Result trend(@RequestParam("clientId") String clientId,
                 @RequestParam(value = "months", required = false) Integer months);
}
