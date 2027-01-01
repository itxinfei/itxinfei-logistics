package com.itxinfei.logistics.feign.courier.fallback;

import com.itxinfei.logistics.DTO.courier.CourierProviderDTO;
import com.itxinfei.logistics.DTO.courier.QuotaScanResult;
import com.itxinfei.logistics.feign.courier.CourierProviderFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;

/**
 * 渠道服务降级：base 不可用时返回空结果，不阻断 Job 调度，也不让管理端页白屏。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@Slf4j
@Component
public class CourierProviderFeignFallback implements CourierProviderFeign {

    @Override
    public List<CourierProviderDTO> list() {
        log.warn("[快递渠道] base 服务不可用，渠道清单返回空");
        return Collections.emptyList();
    }

    @Override
    public CourierProviderDTO update(CourierProviderDTO dto) {
        log.warn("[快递渠道] base 服务不可用，渠道配置未更新: id={}", dto == null ? null : dto.getId());
        return null;
    }

    @Override
    public QuotaScanResult quotaScan() {
        log.warn("[快递渠道配额] base 服务不可用，本次配额扫描跳过");
        return new QuotaScanResult();
    }
}
