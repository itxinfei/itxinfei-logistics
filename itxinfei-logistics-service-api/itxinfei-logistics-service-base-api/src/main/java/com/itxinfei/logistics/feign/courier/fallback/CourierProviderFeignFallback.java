package com.itxinfei.logistics.feign.courier.fallback;

import com.itxinfei.logistics.DTO.courier.QuotaScanResult;
import com.itxinfei.logistics.feign.courier.CourierProviderFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 渠道配额扫描降级：base 不可用时返回空结果，不阻断 Job 调度。
 *
 * @author itxinfei
 * @since 2026-12-30
 */
@Slf4j
@Component
public class CourierProviderFeignFallback implements CourierProviderFeign {

    @Override
    public QuotaScanResult quotaScan() {
        log.warn("[快递渠道配额] base 服务不可用，本次配额扫描跳过");
        return new QuotaScanResult();
    }
}
