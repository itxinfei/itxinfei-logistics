package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.ManagerCustomerCreditLimitFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 管理端客户授信额度（PAY-004 超授信拦截的配套主数据）—— 薄转发至 itxinfei-logistics-oms，
 * 网关前缀 /api/manager/customer-credit-limit。
 *
 * <p>口径：额度与账期在此维护；已用额度由 oms 按未核销未作废的应收账单实时汇总，不落库。</p>
 *
 * <p>权限码用具体码（禁通配：Sa-Token 通配仅对持通配权限的用户生效，
 * 持具体码的普通角色会被误拦 403，2026-10-19 决策留痕口径）。</p>
 */
@RestController
@RequestMapping("customer-credit-limit")
@RequiredArgsConstructor
@Tag(name = "客户授信额度")
public class ManagerCustomerCreditLimitController {

    private final ManagerCustomerCreditLimitFeign creditLimitFeign;

    @Operation(summary = "额度分页")
    @GetMapping("/page")
    @SaCheckPermission("customer:credit-limit:page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "clientId", required = false) String clientId) {
        return creditLimitFeign.page(page, pageSize, clientId);
    }

    @Operation(summary = "单客户额度汇总")
    @GetMapping("/summary")
    @SaCheckPermission("customer:credit-limit:page")
    public Result summary(@RequestParam("clientId") String clientId) {
        return creditLimitFeign.summary(clientId);
    }

    @Operation(summary = "新增额度配置")
    @PostMapping("/save")
    @SaCheckPermission("customer:credit-limit:save")
    public Result save(@RequestBody Map<String, Object> body) {
        return creditLimitFeign.save(body);
    }

    @Operation(summary = "修改额度配置")
    @PostMapping("/update")
    @SaCheckPermission("customer:credit-limit:update")
    public Result update(@RequestBody Map<String, Object> body) {
        return creditLimitFeign.update(body);
    }

    @Operation(summary = "启用或冻结")
    @PostMapping("/status")
    @SaCheckPermission("customer:credit-limit:status")
    public Result changeStatus(@RequestParam("id") Long id, @RequestParam("status") Integer status) {
        return creditLimitFeign.changeStatus(id, status);
    }

    @Operation(summary = "删除额度配置")
    @PostMapping("/delete")
    @SaCheckPermission("customer:credit-limit:delete")
    public Result remove(@RequestParam("id") Long id) {
        return creditLimitFeign.remove(id);
    }
}
