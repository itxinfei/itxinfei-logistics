package com.itxinfei.logistics.feign.outlet;

import com.itxinfei.logistics.DTO.OutletSummaryVO;
import com.itxinfei.logistics.feign.outlet.OutletAggregatorFeignFallback;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;

import java.util.List;

/**
 * 网点库存汇总聚合 Feign（K1，《107》§SPEC-4.1）。
 *
 * <p>调用方为 BFF web-manager；本接口对应聚合服务的 {@code outlet/summary}，
 * 与 WebManagerFeign 同口径，仅内网/BFF 可达。</p>
 */
@FeignClient(name = "itxinfei-logistics-aggregation", fallback = OutletAggregatorFeignFallback.class)
// Spring Cloud 2025 OpenFeign 禁止接口级 @RequestMapping，前缀下沉到各方法路径（URL 不变）
@Hidden
public interface OutletAggregatorFeign {

    /**
     * 三级网点库存汇总树（大屏用）。
     *
     * @return 汇总树；聚合服务异常时返回空列表（降级）
     */
    @GetMapping("outlet/summary")
    List<OutletSummaryVO> summary();
}
