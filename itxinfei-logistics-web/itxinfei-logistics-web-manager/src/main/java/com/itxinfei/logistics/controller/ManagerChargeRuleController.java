package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.ChargeRuleFeign;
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

import java.util.Map;

/**
 * 管理端计费规则维护（P1）—— 薄转发至 itxinfei-logistics-oms，
 * 网关前缀 /api/manager/charge-rule。权限码具体码禁通配。
 */
@RestController
@RequestMapping("charge-rule")
@RequiredArgsConstructor
@Tag(name = "计费规则维护")
public class ManagerChargeRuleController {

    private final ChargeRuleFeign chargeRuleFeign;

    @Operation(summary = "分页查询（不含脚本全文）")
    @GetMapping("/page")
    @SaCheckPermission("finance:charge-rule:page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "ruleKey", required = false) String ruleKey,
                       @RequestParam(value = "keyword", required = false) String keyword) {
        return chargeRuleFeign.page(page, pageSize, ruleKey, keyword);
    }

    @Operation(summary = "规则详情（含脚本全文）")
    @GetMapping("/{id}")
    @SaCheckPermission("finance:charge-rule:detail")
    public Result detail(@PathVariable("id") Long id) {
        return chargeRuleFeign.detail(id);
    }

    @Operation(summary = "新增/修改规则并热重载")
    @PostMapping
    @SaCheckPermission("finance:charge-rule:save")
    public Result save(@RequestBody Map<String, Object> body) {
        return chargeRuleFeign.save(body);
    }

    @Operation(summary = "删除规则并热重载")
    @PostMapping("/{id}/delete")
    @SaCheckPermission("finance:charge-rule:delete")
    public Result delete(@PathVariable("id") Long id) {
        return chargeRuleFeign.delete(id);
    }

    @Operation(summary = "重新加载 Drools 规则")
    @PostMapping("/reload")
    @SaCheckPermission("finance:charge-rule:reload")
    public Result reload() {
        return chargeRuleFeign.reload();
    }
}