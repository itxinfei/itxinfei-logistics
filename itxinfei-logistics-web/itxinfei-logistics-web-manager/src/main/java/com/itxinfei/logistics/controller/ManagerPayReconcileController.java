package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.PayReconcileFeign;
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

import java.util.HashMap;
import java.util.Map;

/**
 * 管理端渠道对账——薄转发至 itxinfei-logistics-oms，网关前缀 /api/manager/finance/pay-reconcile。
 *
 * <p>PAY-04《138》：渠道账单文件导入（前端 exceljs 解析为 rows JSON）、逐笔匹配与差异清单、
 * 批次确认核对。权限码 {@code finance:pay-reconcile:*}（菜单 283/28301~4）。</p>
 *
 * <p>登记态口径（D-65 + Q-X46）：只导入与比对留痕，不产生资金动作；
 * 差异处置复用已有线下/对公核销入口（POD-09）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@RestController
@RequestMapping("finance/pay-reconcile")
@RequiredArgsConstructor
@Tag(name = "渠道对账文件导入与差异比对")
public class ManagerPayReconcileController {

    private final PayReconcileFeign payReconcileFeign;

    @Operation(summary = "对账批次分页")
    @GetMapping("/page")
    @SaCheckPermission("finance:pay-reconcile:page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "channel", required = false) String channel,
                       @RequestParam(value = "status", required = false) Integer status,
                       @RequestParam(value = "beginDate", required = false) String beginDate,
                       @RequestParam(value = "endDate", required = false) String endDate,
                       @RequestParam(value = "keyword", required = false) String keyword) {
        return payReconcileFeign.page(page, pageSize, channel, status, beginDate, endDate, keyword);
    }

    @Operation(summary = "对账批次详情")
    @GetMapping("/{id}")
    @SaCheckPermission("finance:pay-reconcile:detail")
    public Result detail(@PathVariable("id") Long id) {
        return payReconcileFeign.detail(id);
    }

    @Operation(summary = "批次明细分页")
    @GetMapping("/{id}/details")
    @SaCheckPermission("finance:pay-reconcile:detail")
    public Result details(@PathVariable("id") Long id,
                          @RequestParam(value = "page", required = false) Integer page,
                          @RequestParam(value = "pageSize", required = false) Integer pageSize,
                          @RequestParam(value = "matchStatus", required = false) Integer matchStatus,
                          @RequestParam(value = "keyword", required = false) String keyword) {
        return payReconcileFeign.details(id, page, pageSize, matchStatus, keyword);
    }

    @Operation(summary = "导入渠道账单行（rows 数组）")
    @PostMapping("/import")
    @SaCheckPermission("finance:pay-reconcile:import")
    public Result importRows(@RequestBody(required = false) Map<String, Object> body) {
        return payReconcileFeign.importRows(body == null ? new HashMap<>() : body);
    }

    @Operation(summary = "确认核对")
    @PostMapping("/{id}/confirm")
    @SaCheckPermission("finance:pay-reconcile:confirm")
    public Result confirm(@PathVariable("id") Long id,
                          @RequestBody(required = false) Map<String, Object> body) {
        return payReconcileFeign.confirm(id, body == null ? new HashMap<>() : body);
    }
}
