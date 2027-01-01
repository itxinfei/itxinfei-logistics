/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/logistics
 * 描述：EMS 快递对账内部端点（EMS-04）
 */
package com.itxinfei.logistics.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.DTO.EmsReconcileImportDTO;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.EmsReconcileBill;
import com.itxinfei.logistics.service.IEmsReconcileService;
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
 * EMS 快递对账内部端点（EMS-04）。
 *
 * <p>网关无 oms 内部路由，由 itxinfei-logistics-web-manager 聚合层暴露给管理端；
 * 操作人由聚合层从登录态取，内部端点用可选参数接，便于定时任务/MQ 侧无登录态时留空。</p>
 */
@RestController
@RequestMapping("ems/reconcile")
@RequiredArgsConstructor
@Tag(name = "EMS快递对账")
public class EmsReconcileController {

    private final IEmsReconcileService reconcileService;

    /** 导入账单并完成一次匹配 */
    @Operation(summary = "导入快递对账账单")
    @PostMapping("/import")
    public Result importBill(@RequestBody EmsReconcileImportDTO dto,
                             @RequestParam(value = "operator", required = false) Long operator) {
        return Result.ok().put("data", reconcileService.importBill(dto, operator));
    }

    /** 账单分页 */
    @Operation(summary = "对账单分页")
    @GetMapping("/bill/page")
    public Result billPage(@RequestParam(value = "page", defaultValue = "1") Integer page,
                           @RequestParam(value = "pageSize", defaultValue = "10") Integer pageSize,
                           @RequestParam(value = "providerCode", required = false) String providerCode,
                           @RequestParam(value = "billMonth", required = false) String billMonth,
                           @RequestParam(value = "status", required = false) Integer status) {
        Page<EmsReconcileBill> result = reconcileService.billPage(page, pageSize, providerCode, billMonth, status);
        Map<String, Object> data = new HashMap<>();
        data.put("items", result.getRecords());
        data.put("total", result.getTotal());
        data.put("pages", result.getPages());
        data.put("page", result.getCurrent());
        data.put("pageSize", result.getSize());
        return Result.ok().put("data", data);
    }

    /** 账单详情：账单头 + 逐票明细 + 待处理差异数 */
    @Operation(summary = "对账单详情")
    @GetMapping("/bill/{billId}")
    public Result billDetail(@PathVariable("billId") Long billId) {
        return Result.ok().put("data", reconcileService.billDetail(billId));
    }

    /** 重新匹配 */
    @Operation(summary = "重新匹配对账单")
    @PostMapping("/bill/{billId}/reconcile")
    public Result reReconcile(@PathVariable("billId") Long billId,
                              @RequestParam(value = "operator", required = false) Long operator) {
        return Result.ok().put("data", reconcileService.reReconcile(billId, operator));
    }

    /** 处理单条差异 */
    @Operation(summary = "处理对账差异")
    @PostMapping("/item/{itemId}/handle")
    public Result handleItem(@PathVariable("itemId") Long itemId,
                             @RequestParam("handleStatus") Integer handleStatus,
                             @RequestParam(value = "remark", required = false) String remark,
                             @RequestParam(value = "operator", required = false) Long operator) {
        return Result.ok().put("data", reconcileService.handleItem(itemId, handleStatus, remark, operator));
    }

    /** 确认对账单 */
    @Operation(summary = "确认对账单")
    @PostMapping("/bill/{billId}/confirm")
    public Result confirm(@PathVariable("billId") Long billId,
                          @RequestParam(value = "operator", required = false) Long operator) {
        return Result.ok().put("data", reconcileService.confirmBill(billId, operator));
    }

    /** 结算对账单 */
    @Operation(summary = "结算对账单")
    @PostMapping("/bill/{billId}/settle")
    public Result settle(@PathVariable("billId") Long billId,
                         @RequestParam(value = "operator", required = false) Long operator) {
        return Result.ok().put("data", reconcileService.settleBill(billId, operator));
    }

    /** 作废对账单 */
    @Operation(summary = "作废对账单")
    @PostMapping("/bill/{billId}/void")
    public Result voidBill(@PathVariable("billId") Long billId,
                           @RequestParam("reason") String reason,
                           @RequestParam(value = "operator", required = false) Long operator) {
        return Result.ok().put("data", reconcileService.voidBill(billId, reason, operator));
    }
}
