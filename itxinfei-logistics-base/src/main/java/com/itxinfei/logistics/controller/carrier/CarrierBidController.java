package com.itxinfei.logistics.controller.carrier;

import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.controller.support.IdConverter;
import com.itxinfei.logistics.entity.carrier.XfCarrierBid;
import com.itxinfei.logistics.service.carrier.IPdCarrierBidService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;

/**
 * 承运商线路竞价内部接口（CAP-01 ④）。
 *
 * <p>数据/服务层，网关无 /carrier 路由；对外由 itxinfei-logistics-web-manager 聚合
 * {@code /api/manager/carrier/bid/*} 暴露（见 CarrierFeign）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Slf4j
@RestController
@RequestMapping("carrier/bid")
@Tag(name = "承运商线路竞价")
public class CarrierBidController {

    @Autowired
    private IPdCarrierBidService carrierBidService;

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

    @Operation(summary = "新增/修改报价")
    @PostMapping("")
    public Result save(@RequestBody XfCarrierBid bid) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            return Result.ok().put("data", carrierBidService.saveBid(bid, currentOperator()));
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }

    @Operation(summary = "分页查询")
    @GetMapping("/page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "lineId", required = false) Long lineId,
                       @RequestParam(value = "carrierId", required = false) Long carrierId,
                       @RequestParam(value = "priceUnit", required = false) Integer priceUnit,
                       @RequestParam(value = "status", required = false) Integer status) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        return Result.ok().put("data",
                carrierBidService.page(page, pageSize, lineId, carrierId, priceUnit, status));
    }

    @Operation(summary = "启用/停用（1启用 0停用）")
    @PostMapping("/{id}/status")
    public Result changeStatus(@PathVariable("id") Long id,
                               @RequestParam("status") Integer status) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            boolean ok = carrierBidService.changeStatus(id, status, currentOperator());
            return ok ? Result.ok() : Result.error(400, "状态变更失败");
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }

    @Operation(summary = "择优比价（按报价→时效→近一月准时率排序，按线路+计价单位）")
    @GetMapping("/compare")
    public Result compare(@RequestParam("lineId") Long lineId,
                          @RequestParam(value = "priceUnit", required = false) Integer priceUnit,
                          @RequestParam(value = "maxHours", required = false) BigDecimal maxHours) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            return Result.ok().put("data", carrierBidService.compare(lineId, priceUnit, maxHours));
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }

    @Operation(summary = "中标（同线路唯一）")
    @PostMapping("/{id}/award")
    public Result award(@PathVariable("id") Long id) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            boolean ok = carrierBidService.award(id, currentOperator());
            return ok ? Result.ok() : Result.error(400, "中标失败");
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }
}
