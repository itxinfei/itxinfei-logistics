package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.CashReceiptFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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
 * 管理端「线下收款核对」（C18）。
 *
 * <p>外部路径经网关：{@code /api/manager/finance/cash-receipt/**}（StripPrefix=2）。
 * 查看需 {@code finance:cash-receipt:page}，确认 / 争议分别需对应按钮权限；
 * 操作人由 oms 侧从网关注入的 userid 头解析，写操作经 oms OperLogInterceptor 自动审计。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-25
 */
@Slf4j
@RestController
@RequestMapping("finance/cash-receipt")
@RequiredArgsConstructor
@Tag(name = "管理端-线下收款核对")
public class ManagerCashReceiptController {

    private final CashReceiptFeign cashReceiptFeign;

    @Operation(summary = "收款登记分页")
    @SaCheckPermission("finance:cash-receipt:page")
    @GetMapping("page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "status", required = false) Integer status,
                       @RequestParam(value = "orderId", required = false) Long orderId,
                       @RequestParam(value = "driverId", required = false) Long driverId) {
        return cashReceiptFeign.page(page, pageSize, status, orderId, driverId);
    }

    @Operation(summary = "确认收款（仅待核对可操作）")
    @SaCheckPermission("finance:cash-receipt:confirm")
    @PostMapping("{id}/confirm")
    public Result confirm(@PathVariable("id") Long id,
                          @RequestBody(required = false) Map<String, Object> body) {
        Map<String, Object> req = new HashMap<>();
        req.put("id", id);
        if (body != null && body.get("remark") != null) {
            req.put("remark", body.get("remark"));
        }
        return cashReceiptFeign.confirm(req);
    }

    @Operation(summary = "标记争议（原因必填）")
    @SaCheckPermission("finance:cash-receipt:dispute")
    @PostMapping("{id}/dispute")
    public Result dispute(@PathVariable("id") Long id,
                          @RequestBody(required = false) Map<String, Object> body) {
        Object remark = body == null ? null : body.get("remark");
        if (remark == null || remark.toString().isBlank()) {
            // 体验层拦截；oms 服务层对争议备注还有强制校验（验收③）
            return Result.error(400, "标记争议必须填写原因");
        }
        Map<String, Object> req = new HashMap<>();
        req.put("id", id);
        req.put("remark", remark);
        return cashReceiptFeign.dispute(req);
    }
}
