package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.fallback.ShareLinkFeignFallback;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 运单分享链接 Feign（《79》卡 H-5），对接 itxinfei-logistics-oms {@code /share/link/**}
 *
 * <p>只包登录态接口：{@code /share/public/{token}} 是匿名落地接口，
 * 由 H5 直连网关 {@code /api/share/public/**}，不经过管理端 BFF。</p>
 */
@FeignClient(value = "itxinfei-logistics-oms", fallback = ShareLinkFeignFallback.class, path = "/share/link")
@Hidden
public interface ShareLinkFeign {

    @PostMapping("")
    Result create(@RequestParam("orderId") Long orderId,
                  @RequestParam(value = "expireHours", required = false) Integer expireHours,
                  @RequestParam(value = "maxViews", required = false) Integer maxViews,
                  @RequestParam(value = "operatorId", required = false) Long operatorId);

    @GetMapping("/list")
    Result list(@RequestParam("orderId") Long orderId);

    @PostMapping("/{id}/revoke")
    Result revoke(@PathVariable("id") Long id);
}
