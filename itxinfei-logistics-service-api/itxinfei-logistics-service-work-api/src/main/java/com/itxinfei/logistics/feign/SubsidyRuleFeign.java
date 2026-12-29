package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.DTO.SubsidyRuleDTO;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.fallback.SubsidyRuleFeignFallback;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 补贴规则内部 Feign（111），对接 itxinfei-logistics-work /subsidy-rule。
 */
@FeignClient(value = "itxinfei-logistics-work", fallback = SubsidyRuleFeignFallback.class, path = "/subsidy-rule")
@Hidden
public interface SubsidyRuleFeign {

    @PostMapping("/page")
    Result page(@RequestParam(value = "page", required = false) Integer page,
                @RequestParam(value = "pageSize", required = false) Integer pageSize,
                @RequestParam(value = "name", required = false) String name,
                @RequestParam(value = "stationLevel", required = false) Integer stationLevel,
                @RequestParam(value = "orgType", required = false) Integer orgType,
                @RequestParam(value = "enabled", required = false) Integer enabled);

    @GetMapping("/all")
    Result all();

    @GetMapping("/{id}")
    Result detail(@PathVariable("id") Long id);

    /** id 空=新增，非空=更新 */
    @PostMapping("")
    Result save(@RequestBody SubsidyRuleDTO dto);

    @DeleteMapping("/{id}")
    Result remove(@PathVariable("id") Long id);
}
