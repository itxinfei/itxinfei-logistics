package com.itxinfei.logistics.feign.courier;

import com.itxinfei.logistics.DTO.courier.QuotaScanResult;
import com.itxinfei.logistics.feign.courier.fallback.CourierProviderFeignFallback;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;

/**
 * 多快递渠道 Feign（111《111》§SPEC-2.3：配额扫描由 dispatch 的 XXL-Job 触发，
 * 表在 base 域，所以扫描实现在 base，Job 只经本 Feign 调一次）。
 *
 * <p>返回裸 {@link QuotaScanResult}（与 {@code CarrierFeign.carrierIdByPlate} 同口径，
 * 由 ResultUnwrapHandler 解包）。</p>
 *
 * @author itxinfei
 * @since 2026-12-30
 */
@FeignClient(value = "itxinfei-logistics-base", fallback = CourierProviderFeignFallback.class, path = "/courier-provider")
@Hidden
public interface CourierProviderFeign {

    /** 触发一次当前租户的渠道配额扫描；base 不可用时降级为空结果（0 告警） */
    @PostMapping("/quota-scan")
    QuotaScanResult quotaScan();
}
