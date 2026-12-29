package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.DTO.SubsidyRuleDTO;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.SubsidyRuleFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理端补贴规则 —— 薄转发至 itxinfei-logistics-work，网关前缀 /api/manager/subsidy/rules。
 *
 * <p>111《111》§SPEC-3.3。内部服务 itxinfei-logistics-work 网关无路由，由此聚合暴露；
 * 权限码 {@code finance:subsidy:rule:*} 具体码禁通配。互斥校验在 work 服务层
 * （同层级+同经营性质+生效期重叠的按件规则不允许并存，2026-12-29 拍板）。</p>
 */
@RestController
@RequestMapping("subsidy/rules")
@RequiredArgsConstructor
@Tag(name = "补贴规则")
public class ManagerSubsidyRuleController {

    private final SubsidyRuleFeign subsidyRuleFeign;

    @Operation(summary = "规则分页")
    @PostMapping("/page")
    @SaCheckPermission("finance:subsidy:rule:page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "name", required = false) String name,
                       @RequestParam(value = "stationLevel", required = false) Integer stationLevel,
                       @RequestParam(value = "orgType", required = false) Integer orgType,
                       @RequestParam(value = "enabled", required = false) Integer enabled) {
        return subsidyRuleFeign.page(page, pageSize, name, stationLevel, orgType, enabled);
    }

    @Operation(summary = "全部规则")
    @GetMapping("/all")
    @SaCheckPermission("finance:subsidy:rule:list")
    public Result all() {
        return subsidyRuleFeign.all();
    }

    @Operation(summary = "规则详情")
    @GetMapping("/{id}")
    @SaCheckPermission("finance:subsidy:rule:detail")
    public Result detail(@PathVariable("id") Long id) {
        return subsidyRuleFeign.detail(id);
    }

    @Operation(summary = "保存规则（id 空=新增，非空=更新）")
    @PostMapping("")
    @SaCheckPermission("finance:subsidy:rule:save")
    public Result save(@RequestBody(required = false) SubsidyRuleDTO dto) {
        return subsidyRuleFeign.save(dto);
    }

    @Operation(summary = "删除规则")
    @DeleteMapping("/{id}")
    @SaCheckPermission("finance:subsidy:rule:remove")
    public Result remove(@PathVariable("id") Long id) {
        return subsidyRuleFeign.remove(id);
    }
}
