package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.DriverKpiFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;

/**
 * 司机绩效与末端时效（《79》卡 F ①③）—— 管理端薄转发至 itxinfei-logistics-work。
 *
 * <p>权限拆开：看数 {@code kpi:driver:page}，重算 {@code kpi:driver:rebuild}（会写快照表），
 * 末端时效单独 {@code kpi:courier:page}（数据源是派件任务，和司机作业不是一批人）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-15
 */
@RestController
@RequestMapping("kpi")
@RequiredArgsConstructor
@Tag(name = "司机绩效与末端时效")
public class KpiDriverController {

    /** 导出上限：单月司机数远超这个量级说明分页口径有问题，先卡住不静默截断 */
    private static final int EXPORT_MAX_ROWS = 1000;

    private final DriverKpiFeign driverKpiFeign;

    @Operation(summary = "按月重算司机绩效（覆盖式）")
    @PostMapping("/driver/rebuild")
    @SaCheckPermission("kpi:driver:rebuild")
    public Result rebuildDriverKpi(@RequestParam(value = "month", required = false) String month) {
        return driverKpiFeign.rebuild(month);
    }

    @Operation(summary = "司机绩效列表（读快照）")
    @GetMapping("/driver/page")
    @SaCheckPermission("kpi:driver:page")
    public Result driverKpiPage(@RequestParam(value = "page", required = false) Integer page,
                               @RequestParam(value = "pageSize", required = false) Integer pageSize,
                               @RequestParam(value = "month", required = false) String month,
                               @RequestParam(value = "driverId", required = false) Long driverId) {
        return driverKpiFeign.page(page, pageSize, month, driverId);
    }

    @Operation(summary = "末端时效分布（DIS-04，派件 接单→妥投）")
    @GetMapping("/courier/timeliness")
    @SaCheckPermission("kpi:courier:page")
    public Result courierTimeliness(@RequestParam(value = "month", required = false) String month) {
        return driverKpiFeign.courierTimeliness(month);
    }

    /**
     * 导出司机月度绩效（《79》卡 F ④ 计酬关联）。
     *
     * <p>只吐数据行，CSV 由前端组表——与决策留痕、承运商应付导出的既有做法一致
     * （见 {@code views/decision-log}、{@code views/finance/carrierPayable}），
     * 后端不额外引 xlsx 依赖。导出不参与结算计算，仅给 POD-05 司机核算做参考。</p>
     */
    @Operation(summary = "导出司机月度绩效数据行（前端组 CSV）")
    @GetMapping("/driver/export")
    @SaCheckPermission("kpi:driver:export")
    public Result exportDriverKpi(@RequestParam(value = "month", required = false) String month) {
        Result page = driverKpiFeign.page(1, EXPORT_MAX_ROWS, month, null);
        if (page == null || page.get("data") == null) {
            return Result.ok().put("data", new ArrayList<>());
        }
        return Result.ok().put("data", page.get("data"));
    }
}
