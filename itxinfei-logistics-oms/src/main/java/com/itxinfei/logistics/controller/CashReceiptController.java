package com.itxinfei.logistics.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.IdConverter;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.CashReceipt;
import com.itxinfei.logistics.service.ICashReceiptService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 线下现金收款内部数据服务（C18）。
 *
 * <p>网关无 /api/oms 路由，对外由 web-driver（司机上报/本人记录）与
 * web-manager（财务核对）两个 BFF 经 Feign 聚合暴露。写操作（POST）由 oms 的
 * {@code OperLogInterceptor} 自动落 sys_operation_log 审计。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-25
 */
@Slf4j
@RestController
@RequestMapping("cash-receipt")
@Tag(name = "线下现金收款")
public class CashReceiptController {

    @Autowired
    private ICashReceiptService cashReceiptService;

    private Long currentOperator() {
        String userId = RequestContext.getUserId();
        return StringUtils.isBlank(userId) ? null : IdConverter.toLong(userId);
    }

    @Operation(summary = "司机上报现金收款（幂等）")
    @PostMapping("/submit")
    public Result submit(@RequestBody CashReceipt body) {
        if (body == null) {
            return Result.error(400, "请求体不能为空");
        }
        try {
            // driverId 由 web-driver BFF 用登录态覆盖后透传；直连本服务时以 body 为准（内部网络）
            CashReceipt saved = cashReceiptService.submit(body.getOrderId(), body.getDriverId(),
                    body.getAmount(), body.getPhotoUrl(), body.getRemark());
            return Result.ok().put("data", saved);
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "收款登记分页（财务/司机本人）")
    @GetMapping("/page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "status", required = false) Integer status,
                       @RequestParam(value = "orderId", required = false) Long orderId,
                       @RequestParam(value = "driverId", required = false) Long driverId) {
        Page<CashReceipt> p = cashReceiptService.page(page, pageSize, status, orderId, driverId);
        return Result.ok().put("data", p);
    }

    @Operation(summary = "财务确认收款")
    @PostMapping("/confirm")
    public Result confirm(@RequestBody CashReceipt body) {
        if (body == null || body.getId() == null) {
            return Result.error(400, "收款记录ID不能为空");
        }
        try {
            int rows = cashReceiptService.confirm(body.getId(), currentOperator(), body.getRemark());
            return Result.ok().put("data", rows);
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "财务标记争议（原因必填）")
    @PostMapping("/dispute")
    public Result dispute(@RequestBody CashReceipt body) {
        if (body == null || body.getId() == null) {
            return Result.error(400, "收款记录ID不能为空");
        }
        try {
            int rows = cashReceiptService.dispute(body.getId(), currentOperator(), body.getRemark());
            return Result.ok().put("data", rows);
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }
}
