package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.QuotationFeign;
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
 * 管理端报价单（FEAT-003）—— 薄转发至 itxinfei-logistics-oms，
 * 网关前缀 /api/manager/quotation。
 *
 * <p>权限码用具体码（禁通配：Sa-Token 通配仅对持通配权限的用户生效，
 * 持具体码的普通角色会被误拦 403，与既有 finance:* 口径一致）。</p>
 */
@RestController
@RequestMapping("quotation")
@RequiredArgsConstructor
@Tag(name = "报价单")
public class ManagerQuotationController {

    private final QuotationFeign quotationFeign;

    @Operation(summary = "新增/修改报价单")
    @PostMapping
    @SaCheckPermission("finance:quotation:save")
    public Result save(@RequestBody Map<String, Object> body) {
        return quotationFeign.save(body);
    }

    @Operation(summary = "报价单详情（含明细）")
    @GetMapping("/{id}")
    @SaCheckPermission("finance:quotation:page")
    public Result detail(@PathVariable("id") Long id) {
        return quotationFeign.detail(id);
    }

    @Operation(summary = "分页查询")
    @GetMapping("/page")
    @SaCheckPermission("finance:quotation:page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "memberId", required = false) String memberId,
                       @RequestParam(value = "status", required = false) Integer status,
                       @RequestParam(value = "keyword", required = false) String keyword) {
        return quotationFeign.page(page, pageSize, memberId, status, keyword);
    }

    @Operation(summary = "转协议价")
    @PostMapping("/{id}/convert")
    @SaCheckPermission("finance:quotation:convert")
    public Result convert(@PathVariable("id") Long id) {
        return quotationFeign.convert(id);
    }

    @Operation(summary = "作废报价单")
    @PostMapping("/{id}/void")
    @SaCheckPermission("finance:quotation:void")
    public Result voidQuotation(@PathVariable("id") Long id) {
        return quotationFeign.voidQuotation(id);
    }
}
