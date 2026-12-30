package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.kpi.OpsKpiDayFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 运营度量基线（批 0 · 0.1 埋点）—— 管理端月报入口。
 *
 * <p>数据链：base 的 {@code OpsKpiDayAggregateTask} 每日聚合 → {@code base_ops_kpi_day}
 * → 本控制器经 Feign 直读 → 前端月报页（页面见批 0 · 0.2）。</p>
 *
 * <p><b>权限</b>：计划挂 {@code kpi:ops:report} / {@code kpi:ops:day}，随 0.2 看板菜单一并落
 * {@code sys_menu} 后开启；当前端点为内网可达，未挂权限码（与既有 base 侧内部端点同口径）。</p>
 *
 * <p><b>无数据口径</b>：指标无有效数据时快照无行（或 metricValue 为 null），
 * 前端必须显示「未采集」，禁止以 0 冒充（《55》附录 B.1.1 / D-64②）。</p>
 *
 * @author itxinfei
 * @since 2026-12-30
 */
@Slf4j
@RestController
@RequestMapping("kpi/ops")
@RequiredArgsConstructor
@Tag(name = "运营度量基线")
public class OpsKpiController {

    private final OpsKpiDayFeign opsKpiDayFeign;

    @Operation(summary = "月度运营基线报表（月报）")
    @GetMapping("/report")
    public Result report(@RequestParam(value = "tenantId", required = false) String tenantId,
                         @RequestParam(value = "month", required = false) String month) {
        try {
            return opsKpiDayFeign.report(tenantId, month);
        } catch (Exception e) {
            log.error("[运营度量] 月报查询失败: tenantId={}, month={}", tenantId, month, e);
            return Result.error(500, "月报查询失败，请稍后重试");
        }
    }

    @Operation(summary = "按条件查日快照（含明细与口径备注）")
    @GetMapping("/day")
    public Result day(@RequestParam(value = "tenantId", required = false) String tenantId,
                      @RequestParam(value = "startDate", required = false) String startDate,
                      @RequestParam(value = "endDate", required = false) String endDate,
                      @RequestParam(value = "metricCode", required = false) String metricCode) {
        try {
            return opsKpiDayFeign.day(tenantId, startDate, endDate, metricCode);
        } catch (Exception e) {
            log.error("[运营度量] 日快照查询失败: tenantId={}, startDate={}, endDate={}, metricCode={}",
                    tenantId, startDate, endDate, metricCode, e);
            return Result.error(500, "日快照查询失败，请稍后重试");
        }
    }

    @Operation(summary = "触发某日聚合（覆盖式幂等；补数/冒烟用，等价 Job 带参执行）")
    @PostMapping("/aggregate")
    public Result aggregate(@RequestParam(value = "statDate", required = false) String statDate) {
        try {
            return opsKpiDayFeign.aggregate(statDate);
        } catch (Exception e) {
            log.error("[运营度量] 聚合触发失败: statDate={}", statDate, e);
            return Result.error(500, "聚合触发失败，请稍后重试");
        }
    }
}
