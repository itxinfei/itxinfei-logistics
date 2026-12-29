package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.DTO.DensityDrilldownDTO;
import com.itxinfei.logistics.DTO.DensityDrilldownQueryDTO;
import com.itxinfei.logistics.DTO.DensityQueryDTO;
import com.itxinfei.logistics.DTO.HeatPointDTO;
import com.itxinfei.logistics.service.DensityService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 热力图聚合（《92》§SPEC-4.1，M6）。
 *
 * <p>本模块无网关路由，对外一律经 BFF web-manager 的 ManagerDensityController 暴露并收口权限码
 * （与 OutletAggregatorController 同范式），因此本控制器不设 @SaCheckPermission。</p>
 */
@Slf4j
@Tag(name = "热力图聚合")
@RestController
@RequestMapping("density")
public class DensityController {

    @Autowired
    private DensityService densityService;

    /**
     * 网格热力点：type=TRUCK/ORDER/ALARM/STOP/TERMINAL，gridSize 缺省 1.0，bbox 可空。
     *
     * <p>路径订正：卡面原写 /api/density/heatmap，实际经 BFF 暴露为 /api/manager/density/heatmap。</p>
     */
    @Operation(summary = "热力图网格聚合")
    @GetMapping("heatmap")
    public List<HeatPointDTO> heatmap(DensityQueryDTO query) {
        return densityService.heatmap(query);
    }

    /** 点击热力桶下钻：bbox 内 Top N 对象 */
    @Operation(summary = "热力桶下钻明细")
    @GetMapping("drilldown")
    public List<DensityDrilldownDTO> drilldown(DensityDrilldownQueryDTO query) {
        return densityService.drilldown(query);
    }
}
