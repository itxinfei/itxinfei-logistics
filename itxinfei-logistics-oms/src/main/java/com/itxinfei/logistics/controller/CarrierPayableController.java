package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.IdConverter;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.CarrierPayable;
import com.itxinfei.logistics.service.ICarrierPayableService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 承运商应付内部接口（《79》卡 D ①）
 *
 * <p>数据/服务层，网关无 /api/oms 路由；对外由 web-manager 聚合
 * {@code /api/manager/payable/*} 暴露。</p>
 *
 * <p>generate 例外：由 work 在运输任务交付后通过 Feign 触发，系统调用可能没有登录态，
 * 因此不做身份校验（端口本身不对外暴露）；其余读写接口 deny-by-default。</p>
 */
@Slf4j
@RestController
@RequestMapping("carrier-payable")
@Tag(name = "承运商应付")
public class CarrierPayableController {

    @Autowired
    private ICarrierPayableService carrierPayableService;

    private Long currentOperator() {
        String userId = RequestContext.getUserId();
        return StringUtils.isBlank(userId) ? null : IdConverter.toLong(userId);
    }

    private Result denyIfNoIdentity() {
        if (StringUtils.isBlank(RequestContext.getUserId())) {
            return Result.error(401, "未登录或身份信息缺失");
        }
        return null;
    }

    @Operation(summary = "生成应付（运输任务完成触发，幂等）")
    @PostMapping("/generate")
    public Result generate(@RequestParam("tranOrderId") Long tranOrderId,
                           @RequestParam("carrierId") Long carrierId,
                           @RequestParam(value = "truckId", required = false) Long truckId) {
        CarrierPayable payable = carrierPayableService.generate(tranOrderId, carrierId, truckId, currentOperator());
        return Result.ok().put("data", payable);
    }

    @Operation(summary = "应付分页")
    @GetMapping("/page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "payableNo", required = false) String payableNo,
                       @RequestParam(value = "carrierId", required = false) Long carrierId,
                       @RequestParam(value = "status", required = false) Integer status) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        return Result.ok().put("data", carrierPayableService.page(page, pageSize, payableNo, carrierId, status));
    }

    @Operation(summary = "确认应付（0→1）")
    @PostMapping("/{id}/confirm")
    public Result confirm(@PathVariable("id") Long id,
                          @RequestParam(value = "remark", required = false) String remark) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        boolean ok = carrierPayableService.confirm(id, currentOperator(), remark);
        return ok ? Result.ok() : Result.error(400, "确认失败：应付不存在或状态非待确认");
    }

    @Operation(summary = "核销应付（1→2）")
    @PostMapping("/{id}/write-off")
    public Result writeOff(@PathVariable("id") Long id) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        boolean ok = carrierPayableService.writeOff(id, currentOperator());
        return ok ? Result.ok() : Result.error(400, "核销失败：应付不存在或状态非已确认");
    }

    @Operation(summary = "承运商月结对账单（按承运商+自然月实时汇总）")
    @Operation(summary = "按月取应付明细（内部端点：卡 F 承运商绩效取数用）")
    @GetMapping("/month-detail")
    public Result monthDetail(@RequestParam(value = "month", required = false) String month) {
        try {
            return Result.ok().put("data", carrierPayableService.monthDetail(month));
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }

    @GetMapping("/monthly-summary")
    public Result monthlySummary(@RequestParam("carrierId") Long carrierId,
                                 @RequestParam(value = "month", required = false) String month) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            return Result.ok().put("data", carrierPayableService.monthlySummary(carrierId, month));
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }

    @Operation(summary = "承运商月结对账单导出（字段白名单 + 导出留痕）")
    @GetMapping("/monthly-export")
    public Result monthlyExport(@RequestParam("carrierId") Long carrierId,
                                @RequestParam(value = "month", required = false) String month) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            return Result.ok().put("data", carrierPayableService.exportRows(carrierId, month, currentOperator()));
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }
}
