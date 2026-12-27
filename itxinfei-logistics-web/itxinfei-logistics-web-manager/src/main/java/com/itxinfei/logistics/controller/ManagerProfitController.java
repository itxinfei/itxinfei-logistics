package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.ProfitFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 管理端利润核算—— 薄转发至 itxinfei-logistics-work，网关前缀 /api/manager/profit。
 *
 * <p>P0-6d/FIN-4 的网关暴露层（V1 只做毛利；drill 钻取 P1）。
 * 权限码 {@code finance:profit:*}。C26（《96》§SPEC-4）新增分摊重算/查询与配置端点，
 * 不新增菜单与权限码，复用本域通配权限。</p>
 */
@RestController
@RequestMapping("profit")
@RequiredArgsConstructor
@Tag(name = "利润核算")
public class ManagerProfitController {

    private final ProfitFeign profitFeign;

    @Operation(summary = "单趟利润")
    @GetMapping("/task/{taskId}")
    @SaCheckPermission("finance:profit:*")
    public Result taskProfit(@PathVariable("taskId") Long taskId) {
        return profitFeign.taskProfit(taskId);
    }

    @Operation(summary = "单订单利润(C26 起优先读分摊结果)")
    @GetMapping("/order/{orderId}")
    @SaCheckPermission("finance:profit:*")
    public Result orderProfit(@PathVariable("orderId") Long orderId) {
        return profitFeign.orderProfit(orderId);
    }

    @Operation(summary = "利润汇总(按月)")
    @GetMapping("/summary")
    @SaCheckPermission("finance:profit:*")
    public Result summary() {
        return profitFeign.summary();
    }

    @Operation(summary = "利润排行(最赚/最亏)")
    @GetMapping("/ranking")
    @SaCheckPermission("finance:profit:*")
    public Result ranking() {
        return profitFeign.ranking();
    }

    // ============================ C26 精细分摊 ============================

    @Operation(summary = "C26 按趟重算成本分摊")
    @PostMapping("/allocation/task/{taskId}")
    @SaCheckPermission("finance:profit:*")
    public Result allocateTask(@PathVariable("taskId") Long taskId,
                               @RequestBody(required = false) Map<String, Object> body) {
        return profitFeign.allocateTask(taskId, body);
    }

    @Operation(summary = "C26 查询趟分摊明细")
    @GetMapping("/allocation/task/{taskId}")
    @SaCheckPermission("finance:profit:*")
    public Result listTaskAllocation(@PathVariable("taskId") Long taskId) {
        return profitFeign.listTaskAllocation(taskId);
    }

    @Operation(summary = "C26 查询订单分摊明细")
    @GetMapping("/allocation/order/{orderId}")
    @SaCheckPermission("finance:profit:*")
    public Result listOrderAllocation(@PathVariable("orderId") Long orderId) {
        return profitFeign.listOrderAllocation(orderId);
    }

    @Operation(summary = "C26 查询分摊策略/比例配置")
    @GetMapping("/share-config")
    @SaCheckPermission("finance:profit:*")
    public Result listShareConfig(@RequestParam(value = "taskId", required = false) Long taskId) {
        return profitFeign.listShareConfig(taskId);
    }

    @Operation(summary = "C26 保存分摊策略/比例配置")
    @PostMapping("/share-config")
    @SaCheckPermission("finance:profit:*")
    public Result saveShareConfig(@RequestBody Map<String, Object> body) {
        return profitFeign.saveShareConfig(body);
    }
}
