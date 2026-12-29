package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.DTO.DensityDrilldownDTO;
import com.itxinfei.logistics.DTO.HeatPointDTO;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.density.DensityFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 热力图（《92》§SPEC-4.1，M6）：聚合层无网关路由，统一在 BFF 收口。
 *
 * <p>对外路径 /api/manager/density/**（卡面原写 /api/density/**，与仓库既有「聚合层不直连网关」范式不符，
 * 已在《92》§SPEC-4.1 订正）。权限码 heatmap:view 为规划新增码，随本实现登记 sys_menu。</p>
 */
@Slf4j
@Tag(name = "热力图")
@RestController
@RequestMapping("/density")
public class ManagerDensityController {

    @Autowired
    private DensityFeign densityFeign;

    @Operation(summary = "热力图网格聚合")
    @GetMapping("/heatmap")
    @SaCheckPermission("heatmap:view")
    public Result heatmap(@RequestParam("type") String type,
                          @RequestParam(value = "startTime", required = false) String startTime,
                          @RequestParam(value = "endTime", required = false) String endTime,
                          @RequestParam(value = "gridSize", required = false) String gridSize,
                          @RequestParam(value = "swLat", required = false) String swLat,
                          @RequestParam(value = "swLng", required = false) String swLng,
                          @RequestParam(value = "neLat", required = false) String neLat,
                          @RequestParam(value = "neLng", required = false) String neLng) {
        List<HeatPointDTO> points = densityFeign.heatmap(type, startTime, endTime, gridSize,
                swLat, swLng, neLat, neLng);
        return Result.ok().put("data", points);
    }

    @Operation(summary = "热力桶下钻明细")
    @GetMapping("/drilldown")
    @SaCheckPermission("heatmap:view")
    public Result drilldown(@RequestParam("type") String type,
                            @RequestParam("swLat") String swLat,
                            @RequestParam("swLng") String swLng,
                            @RequestParam("neLat") String neLat,
                            @RequestParam("neLng") String neLng,
                            @RequestParam(value = "limit", required = false) Integer limit,
                            @RequestParam(value = "startTime", required = false) String startTime,
                            @RequestParam(value = "endTime", required = false) String endTime) {
        List<DensityDrilldownDTO> rows = densityFeign.drilldown(type, swLat, swLng, neLat, neLng,
                limit, startTime, endTime);
        return Result.ok().put("data", rows);
    }
}
