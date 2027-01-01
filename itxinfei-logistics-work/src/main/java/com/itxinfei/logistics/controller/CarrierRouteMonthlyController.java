package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.DTO.CarrierRouteMonthlySaveDTO;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.routemonthly.WorkCarrierRouteMonthly;
import com.itxinfei.logistics.service.routemonthly.IWorkCarrierRouteMonthlyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 承运商固定路线包月接口（FTL-02）：协议维护与月度核销。
 *
 * <p>对外由 manager BFF {@code /api/manager/dispatch/carrier-route-monthly/*} 暴露。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Slf4j
@RestController
@RequestMapping("carrier-route-monthly")
@RequiredArgsConstructor
@Tag(name = "承运商固定路线包月")
public class CarrierRouteMonthlyController {

    private final IWorkCarrierRouteMonthlyService routeMonthlyService;

    private Result denyIfNoIdentity() {
        if (StringUtils.isBlank(RequestContext.getUserId())) {
            return Result.error(401, "未登录或身份信息缺失");
        }
        return null;
    }

    @Operation(summary = "包月协议分页")
    @GetMapping
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "carrierId", required = false) Long carrierId,
                       @RequestParam(value = "transportLineId", required = false) Long transportLineId,
                       @RequestParam(value = "status", required = false) Integer status,
                       @RequestParam(value = "keyword", required = false) String keyword) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            return Result.ok().put("data", routeMonthlyService.pageMonthly(
                    page, pageSize, carrierId, transportLineId, status, keyword));
        } catch (IllegalArgumentException e) {
            return Result.error(e.getMessage());
        }
    }

    @Operation(summary = "新增或编辑包月协议")
    @PostMapping("/save")
    public Result save(@RequestBody CarrierRouteMonthlySaveDTO dto) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            return Result.ok().put("data", routeMonthlyService.saveMonthly(toEntity(dto), currentUserId()));
        } catch (IllegalArgumentException e) {
            return Result.error(e.getMessage());
        }
    }

    @Operation(summary = "终止包月协议（原因必填）")
    @PostMapping("/{id}/terminate")
    public Result terminate(@PathVariable("id") Long id,
                            @RequestParam(value = "reason", required = false) String reason) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            return Result.ok().put("data", routeMonthlyService.terminateMonthly(id, reason, currentUserId()));
        } catch (IllegalArgumentException e) {
            return Result.error(e.getMessage());
        }
    }

    @Operation(summary = "月度核销试算（不落库）")
    @GetMapping("/{monthlyId}/bill-preview")
    public Result preview(@PathVariable("monthlyId") Long monthlyId,
                          @RequestParam(value = "billingMonth", required = false) String billingMonth) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            return Result.ok().put("data", routeMonthlyService.previewBill(monthlyId, billingMonth));
        } catch (IllegalArgumentException e) {
            return Result.error(e.getMessage());
        }
    }

    @Operation(summary = "生成月度核销单")
    @PostMapping("/{monthlyId}/bill")
    public Result generateBill(@PathVariable("monthlyId") Long monthlyId,
                               @RequestParam(value = "billingMonth", required = false) String billingMonth) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            return Result.ok().put("data",
                    routeMonthlyService.generateBill(monthlyId, billingMonth, currentUserId()));
        } catch (IllegalArgumentException e) {
            return Result.error(e.getMessage());
        }
    }

    @Operation(summary = "核销单分页")
    @GetMapping("/bill/page")
    public Result billPage(@RequestParam(value = "page", required = false) Integer page,
                           @RequestParam(value = "pageSize", required = false) Integer pageSize,
                           @RequestParam(value = "monthlyId", required = false) Long monthlyId,
                           @RequestParam(value = "carrierId", required = false) Long carrierId,
                           @RequestParam(value = "billingMonth", required = false) String billingMonth,
                           @RequestParam(value = "status", required = false) Integer status) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            return Result.ok().put("data", routeMonthlyService.pageBill(
                    page, pageSize, monthlyId, carrierId, billingMonth, status));
        } catch (IllegalArgumentException e) {
            return Result.error(e.getMessage());
        }
    }

    @Operation(summary = "核销单详情（含逐趟明细）")
    @GetMapping("/bill/{billId}")
    public Result billDetail(@PathVariable("billId") Long billId) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            return Result.ok().put("data", routeMonthlyService.billDetail(billId));
        } catch (IllegalArgumentException e) {
            return Result.error(e.getMessage());
        }
    }

    @Operation(summary = "确认核销单")
    @PostMapping("/bill/{billId}/confirm")
    public Result confirmBill(@PathVariable("billId") Long billId) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            return Result.ok().put("data", routeMonthlyService.confirmBill(billId, currentUserId()));
        } catch (IllegalArgumentException e) {
            return Result.error(e.getMessage());
        }
    }

    @Operation(summary = "登记核销单已结算")
    @PostMapping("/bill/{billId}/settle")
    public Result settleBill(@PathVariable("billId") Long billId) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            return Result.ok().put("data", routeMonthlyService.settleBill(billId, currentUserId()));
        } catch (IllegalArgumentException e) {
            return Result.error(e.getMessage());
        }
    }

    @Operation(summary = "作废核销单（原因必填，释放趟次）")
    @PostMapping("/bill/{billId}/void")
    public Result voidBill(@PathVariable("billId") Long billId,
                           @RequestParam(value = "reason", required = false) String reason) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            return Result.ok().put("data", routeMonthlyService.voidBill(billId, reason, currentUserId()));
        } catch (IllegalArgumentException e) {
            return Result.error(e.getMessage());
        }
    }

    /** 保存请求 → 实体（只搬可编辑字段，状态/审计由服务层决定） */
    private static WorkCarrierRouteMonthly toEntity(CarrierRouteMonthlySaveDTO dto) {
        if (dto == null) {
            return null;
        }
        WorkCarrierRouteMonthly form = new WorkCarrierRouteMonthly();
        form.setId(dto.getId());
        form.setCarrierId(dto.getCarrierId());
        form.setCarrierName(dto.getCarrierName());
        form.setTransportLineId(dto.getTransportLineId());
        form.setTransportLineName(dto.getTransportLineName());
        form.setTripsId(dto.getTripsId());
        form.setTripsName(dto.getTripsName());
        form.setPeriodStart(dto.getPeriodStart());
        form.setPeriodEnd(dto.getPeriodEnd());
        form.setMonthlyAmount(dto.getMonthlyAmount());
        form.setIncludedTrips(dto.getIncludedTrips());
        form.setExcessUnitPrice(dto.getExcessUnitPrice());
        form.setSettleDay(dto.getSettleDay());
        form.setRemark(dto.getRemark());
        return form;
    }

    private Long currentUserId() {
        String userId = RequestContext.getUserId();
        if (StringUtils.isBlank(userId)) {
            return null;
        }
        try {
            return Long.valueOf(userId.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
