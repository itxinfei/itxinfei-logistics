package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.OfflinePaymentFeign;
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
 * 管理端「对公到账核销」（C18-POD-09，《133》AC-3）。
 *
 * <p>外部路径经网关：{@code /api/manager/finance/offline-payment/**}（StripPrefix=2，按《133》拍板 3 统一命名）；
 * 薄转发 itxinfei-logistics-oms {@code /offline-payment}。操作人由 oms 从网关注入的 userid 头解析。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-26
 */
@Slf4j
@RestController
@RequestMapping("finance/offline-payment")
@RequiredArgsConstructor
@Tag(name = "管理端-对公到账核销")
public class ManagerOfflinePaymentController {

    private final OfflinePaymentFeign offlinePaymentFeign;

    @Operation(summary = "可选应收结算单")
    @SaCheckPermission("finance:offline-payment:page")
    @GetMapping("settlement-options")
    public Result settlementOptions() {
        return offlinePaymentFeign.settlementOptions();
    }

    @Operation(summary = "对公到账分页")
    @SaCheckPermission("finance:offline-payment:page")
    @GetMapping("page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "status", required = false) Integer status,
                       @RequestParam(value = "settlementOrderId", required = false) Long settlementOrderId,
                       @RequestParam(value = "keyword", required = false) String keyword) {
        return offlinePaymentFeign.page(page, pageSize, status, settlementOrderId, keyword);
    }

    @Operation(summary = "录款（对公回单号幂等）")
    @SaCheckPermission("finance:offline-payment:submit")
    @PostMapping("submit")
    public Result submit(@RequestBody Map<String, Object> body) {
        return offlinePaymentFeign.submit(body == null ? new HashMap<>() : body);
    }

    @Operation(summary = "关联结算单（仅待核销）")
    @SaCheckPermission("finance:offline-payment:bind")
    @PostMapping("{id}/bind")
    public Result bind(@PathVariable("id") Long id, @RequestBody Map<String, Object> body) {
        return offlinePaymentFeign.bind(id, body == null ? new HashMap<>() : body);
    }

    @Operation(summary = "核销（PENDING → CONFIRMED）")
    @SaCheckPermission("finance:offline-payment:confirm")
    @PostMapping("{id}/confirm")
    public Result confirm(@PathVariable("id") Long id,
                          @RequestBody(required = false) Map<String, Object> body) {
        return offlinePaymentFeign.confirm(id, body);
    }

    @Operation(summary = "标记争议（原因必填）")
    @SaCheckPermission("finance:offline-payment:dispute")
    @PostMapping("{id}/dispute")
    public Result dispute(@PathVariable("id") Long id, @RequestBody Map<String, Object> body) {
        return offlinePaymentFeign.dispute(id, body == null ? new HashMap<>() : body);
    }
}
