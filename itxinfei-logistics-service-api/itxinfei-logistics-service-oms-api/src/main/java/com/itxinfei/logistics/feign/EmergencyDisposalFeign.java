package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.DTO.EmergencyDisposalCreateDTO;
import com.itxinfei.logistics.DTO.EmergencyDisposalQueryDTO;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.fallback.EmergencyDisposalFeignFallback;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 应急处置 Feign（《79》卡 H-7 / MON-01），对接 itxinfei-logistics-oms {@code /emergency/disposal}
 *
 * <p>由 itxinfei-logistics-web-manager 薄转发；oms 没有独立网关路由，管理端一律走 BFF。</p>
 */
@FeignClient(value = "itxinfei-logistics-oms", fallback = EmergencyDisposalFeignFallback.class,
        path = "/emergency/disposal")
@Hidden
public interface EmergencyDisposalFeign {

    @PostMapping("")
    Result create(@RequestBody EmergencyDisposalCreateDTO dto);

    @PostMapping("/page")
    Result page(@RequestBody EmergencyDisposalQueryDTO query);

    @GetMapping("/{id}")
    Result detail(@PathVariable("id") Long id);

    @PostMapping("/{id}/close")
    Result close(@PathVariable("id") Long id,
                 @RequestParam("handleRemark") String handleRemark,
                 @RequestParam(value = "handlerId", required = false) Long handlerId,
                 @RequestParam(value = "handlerName", required = false) String handlerName);
}
