package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.RateCardFeign;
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
 * 管理端费率卡（FEAT-004）—— 薄转发至 itxinfei-logistics-oms，
 * 网关前缀 /api/manager/rate-card。权限码具体码禁通配。
 *
 * <p>详情复用「查询」权限码（查看卡片明细属于查询范畴），菜单脚本未单列 detail 按钮。</p>
 */
@RestController
@RequestMapping("rate-card")
@RequiredArgsConstructor
@Tag(name = "费率卡")
public class ManagerRateCardController {

    private final RateCardFeign rateCardFeign;

    @Operation(summary = "分页查询（不含明细）")
    @GetMapping("/page")
    @SaCheckPermission("finance:rate-card:page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "keyword", required = false) String keyword,
                       @RequestParam(value = "status", required = false) Integer status,
                       @RequestParam(value = "receiverCityId", required = false) String receiverCityId) {
        return rateCardFeign.page(page, pageSize, keyword, status, receiverCityId);
    }

    @Operation(summary = "详情（卡头 + 明细）")
    @GetMapping("/{id}")
    @SaCheckPermission("finance:rate-card:page")
    public Result detail(@PathVariable("id") Long id) {
        return rateCardFeign.detail(id);
    }

    @Operation(summary = "新增/修改费率卡（含明细整体覆盖）")
    @PostMapping
    @SaCheckPermission("finance:rate-card:save")
    public Result save(@RequestBody Map<String, Object> body) {
        return rateCardFeign.save(body);
    }

    @Operation(summary = "发布费率卡（发布前完整校验）")
    @PostMapping("/{id}/publish")
    @SaCheckPermission("finance:rate-card:publish")
    public Result publish(@PathVariable("id") Long id) {
        return rateCardFeign.publish(id);
    }

    @Operation(summary = "停用费率卡（不再参与计费）")
    @PostMapping("/{id}/disable")
    @SaCheckPermission("finance:rate-card:disable")
    public Result disable(@PathVariable("id") Long id) {
        return rateCardFeign.disable(id);
    }

    @Operation(summary = "启用费率卡（回到已发布态）")
    @PostMapping("/{id}/enable")
    @SaCheckPermission("finance:rate-card:enable")
    public Result enable(@PathVariable("id") Long id) {
        return rateCardFeign.enable(id);
    }
}
