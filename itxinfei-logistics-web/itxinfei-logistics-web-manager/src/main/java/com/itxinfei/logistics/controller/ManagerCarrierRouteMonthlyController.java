package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.DTO.CarrierRouteMonthlySaveDTO;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.CarrierRouteMonthlyFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 承运商固定路线包月管理端 API（FTL-02）。
 *
 * <p>路径前缀 {@code /dispatch/carrier-route-monthly}，与调度域同域。所有端点直接透传
 * WORK 侧的 {@link Result}（含 code/msg/data），BFF 不做「失败当成功」的兜底。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@RestController
@Tag(name = "承运商固定路线包月API")
@RequestMapping("dispatch/carrier-route-monthly")
public class ManagerCarrierRouteMonthlyController {

    private final CarrierRouteMonthlyFeign carrierRouteMonthlyFeign;

    public ManagerCarrierRouteMonthlyController(CarrierRouteMonthlyFeign carrierRouteMonthlyFeign) {
        this.carrierRouteMonthlyFeign = carrierRouteMonthlyFeign;
    }

    @Operation(summary = "包月协议分页")
    @GetMapping("/page")
    @SaCheckPermission("carrierroute:list")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "carrierId", required = false) Long carrierId,
                       @RequestParam(value = "transportLineId", required = false) Long transportLineId,
                       @RequestParam(value = "status", required = false) Integer status,
                       @RequestParam(value = "keyword", required = false) String keyword) {
        return carrierRouteMonthlyFeign.pageMonthly(page, pageSize, carrierId, transportLineId, status, keyword);
    }

    @Operation(summary = "新增或编辑包月协议")
    @PostMapping("/save")
    @SaCheckPermission("carrierroute:operate")
    public Result save(@RequestBody CarrierRouteMonthlySaveDTO dto) {
        return carrierRouteMonthlyFeign.saveMonthly(dto);
    }

    @Operation(summary = "终止包月协议")
    @PostMapping("/{id}/terminate")
    @SaCheckPermission("carrierroute:operate")
    public Result terminate(@PathVariable("id") Long id,
                            @RequestParam(value = "reason", required = false) String reason) {
        return carrierRouteMonthlyFeign.terminate(id, reason);
    }

    @Operation(summary = "月度核销试算")
    @GetMapping("/{monthlyId}/bill-preview")
    @SaCheckPermission("carrierroute:list")
    public Result preview(@PathVariable("monthlyId") Long monthlyId,
                          @RequestParam(value = "billingMonth", required = false) String billingMonth) {
        return carrierRouteMonthlyFeign.previewBill(monthlyId, billingMonth);
    }

    @Operation(summary = "生成月度核销单")
    @PostMapping("/{monthlyId}/bill")
    @SaCheckPermission("carrierroute:operate")
    public Result generateBill(@PathVariable("monthlyId") Long monthlyId,
                               @RequestParam(value = "billingMonth", required = false) String billingMonth) {
        return carrierRouteMonthlyFeign.generateBill(monthlyId, billingMonth);
    }

    @Operation(summary = "核销单分页")
    @GetMapping("/bill/page")
    @SaCheckPermission("carrierroute:list")
    public Result billPage(@RequestParam(value = "page", required = false) Integer page,
                           @RequestParam(value = "pageSize", required = false) Integer pageSize,
                           @RequestParam(value = "monthlyId", required = false) Long monthlyId,
                           @RequestParam(value = "carrierId", required = false) Long carrierId,
                           @RequestParam(value = "billingMonth", required = false) String billingMonth,
                           @RequestParam(value = "status", required = false) Integer status) {
        return carrierRouteMonthlyFeign.pageBill(page, pageSize, monthlyId, carrierId, billingMonth, status);
    }

    @Operation(summary = "核销单详情")
    @GetMapping("/bill/{billId}")
    @SaCheckPermission("carrierroute:list")
    public Result billDetail(@PathVariable("billId") Long billId) {
        return carrierRouteMonthlyFeign.billDetail(billId);
    }

    @Operation(summary = "确认核销单")
    @PostMapping("/bill/{billId}/confirm")
    @SaCheckPermission("carrierroute:operate")
    public Result confirm(@PathVariable("billId") Long billId) {
        return carrierRouteMonthlyFeign.confirmBill(billId);
    }

    @Operation(summary = "登记核销单已结算")
    @PostMapping("/bill/{billId}/settle")
    @SaCheckPermission("carrierroute:operate")
    public Result settle(@PathVariable("billId") Long billId) {
        return carrierRouteMonthlyFeign.settleBill(billId);
    }

    @Operation(summary = "作废核销单")
    @PostMapping("/bill/{billId}/void")
    @SaCheckPermission("carrierroute:operate")
    public Result voidBill(@PathVariable("billId") Long billId,
                           @RequestParam(value = "reason", required = false) String reason) {
        return carrierRouteMonthlyFeign.voidBill(billId, reason);
    }
}
