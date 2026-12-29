package com.itxinfei.logistics.feign.density;

import com.itxinfei.logistics.DTO.DensityDrilldownDTO;
import com.itxinfei.logistics.DTO.HeatPointDTO;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;

/**
 * 热力图聚合 Feign（《92》§SPEC-4.1，M6）。
 *
 * <p>调用方为 BFF web-manager；对应聚合服务的 {@code density/heatmap} 与 {@code density/drilldown}。
 * 缺省时间窗、gridSize 归一化在聚合层做，BFF 只做透传与权限收口。</p>
 */
@FeignClient(name = "itxinfei-logistics-aggregation", fallback = DensityFeignFallback.class)
// Spring Cloud 2025 OpenFeign 禁止接口级 @RequestMapping，前缀下沉到各方法路径（URL 不变）
@Hidden
public interface DensityFeign {

    /** 网格热力点（TRUCK/ORDER/ALARM/STOP/TERMINAL）；bbox 可空，gridSize 缺省 1.0 */
    @GetMapping("density/heatmap")
    List<HeatPointDTO> heatmap(@RequestParam("type") String type,
                               @RequestParam(value = "startTime", required = false) String startTime,
                               @RequestParam(value = "endTime", required = false) String endTime,
                               @RequestParam(value = "gridSize", required = false) String gridSize,
                               @RequestParam(value = "swLat", required = false) String swLat,
                               @RequestParam(value = "swLng", required = false) String swLng,
                               @RequestParam(value = "neLat", required = false) String neLat,
                               @RequestParam(value = "neLng", required = false) String neLng);

    /** 热力桶下钻：bbox 内 Top N 对象 */
    @GetMapping("density/drilldown")
    List<DensityDrilldownDTO> drilldown(@RequestParam("type") String type,
                                        @RequestParam("swLat") String swLat,
                                        @RequestParam("swLng") String swLng,
                                        @RequestParam("neLat") String neLat,
                                        @RequestParam("neLng") String neLng,
                                        @RequestParam(value = "limit", required = false) Integer limit,
                                        @RequestParam(value = "startTime", required = false) String startTime,
                                        @RequestParam(value = "endTime", required = false) String endTime);
}
