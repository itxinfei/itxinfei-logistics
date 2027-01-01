package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.CostExpenseFeign;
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
 * 管理端成本票据——薄转发至 itxinfei-logistics-oms，网关前缀 /api/manager/finance/cost-expense。
 *
 * <p>C23《133》AC-6：加油/ETC 票据手工登记、Excel 导入（前端 exceljs 解析为 rows JSON）、
 * 审核通过/驳回、待归集补关联趟次。权限码 {@code finance:cost-expense:*}（菜单 279/27901~3）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-27
 */
@RestController
@RequestMapping("finance/cost-expense")
@RequiredArgsConstructor
@Tag(name = "成本票据采集与审核")
public class ManagerCostExpenseController {

    private final CostExpenseFeign costExpenseFeign;

    @Operation(summary = "成本票据分页")
    @GetMapping("/page")
    @SaCheckPermission("finance:cost-expense:page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "status", required = false) String status,
                       @RequestParam(value = "costType", required = false) String costType,
                       @RequestParam(value = "collectStatus", required = false) String collectStatus,
                       @RequestParam(value = "plateNo", required = false) String plateNo,
                       @RequestParam(value = "keyword", required = false) String keyword,
                       @RequestParam(value = "beginTime", required = false) String beginTime,
                       @RequestParam(value = "endTime", required = false) String endTime) {
        return costExpenseFeign.page(page, pageSize, status, costType, collectStatus,
                plateNo, keyword, beginTime, endTime);
    }

    @Operation(summary = "手工登记票据")
    @PostMapping("/submit")
    @SaCheckPermission("finance:cost-expense:import")
    public Result submit(@RequestBody(required = false) Map<String, Object> body) {
        return costExpenseFeign.submit(body == null ? new HashMap<>() : body);
    }

    @Operation(summary = "Excel 行批量导入（rows 数组）")
    @PostMapping("/import")
    @SaCheckPermission("finance:cost-expense:import")
    public Result importRows(@RequestBody(required = false) Map<String, Object> body) {
        return costExpenseFeign.importRows(body == null ? new HashMap<>() : body);
    }

    @Operation(summary = "审核通过（有趟次同事务回写趟成本）")
    @PostMapping("/{id}/approve")
    @SaCheckPermission("finance:cost-expense:approve")
    public Result approve(@PathVariable("id") Long id,
                          @RequestBody(required = false) Map<String, Object> body) {
        return costExpenseFeign.approve(id, body == null ? new HashMap<>() : body);
    }

    @Operation(summary = "审核驳回（原因必填）")
    @PostMapping("/{id}/reject")
    @SaCheckPermission("finance:cost-expense:approve")
    public Result reject(@PathVariable("id") Long id,
                         @RequestBody(required = false) Map<String, Object> body) {
        return costExpenseFeign.reject(id, body == null ? new HashMap<>() : body);
    }

    @Operation(summary = "待归集票据补关联趟次")
    @PostMapping("/{id}/link-task")
    @SaCheckPermission("finance:cost-expense:approve")
    public Result linkTask(@PathVariable("id") Long id,
                           @RequestBody(required = false) Map<String, Object> body) {
        return costExpenseFeign.linkTask(id, body == null ? new HashMap<>() : body);
    }
}
