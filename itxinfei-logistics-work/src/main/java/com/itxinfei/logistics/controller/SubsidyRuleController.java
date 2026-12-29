package com.itxinfei.logistics.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.DTO.SubsidyRuleDTO;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.SubsidyRule;
import com.itxinfei.logistics.service.ISubsidyRuleService;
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

import java.util.List;

/**
 * 补贴规则内部接口 —— 111（《111》§SPEC-3.3，管理端前缀 /api/manager/subsidy/rules）。
 *
 * <p>数据/服务层，网关无 /api/work 路由，对外由 itxinfei-logistics-web-manager 聚合暴露。
 * 与司机结算不同，本域端点不强制登录态：月结 Job 经 Feign 调用时线程内没有登录用户，
 * 操作人允许为空（审计列可空）；运营操作的准入由 BFF 的 Sa-Token 权限码把守，
 * 且 work 无独立网关入口，外部不可直达。</p>
 */
@RestController
@RequestMapping("subsidy-rule")
@RequiredArgsConstructor
@Tag(name = "补贴规则")
public class SubsidyRuleController {

    private final ISubsidyRuleService subsidyRuleService;

    /** RequestContext.userId(String) → Long；系统任务/缺失时为 null */
    private Long operatorId() {
        try {
            String userId = RequestContext.getUserId();
            return userId == null || userId.isBlank() ? null : Long.valueOf(userId.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @Operation(summary = "规则分页")
    @PostMapping("/page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "name", required = false) String name,
                       @RequestParam(value = "stationLevel", required = false) Integer stationLevel,
                       @RequestParam(value = "orgType", required = false) Integer orgType,
                       @RequestParam(value = "enabled", required = false) Integer enabled) {
        Page<SubsidyRule> p = subsidyRuleService.page(page, pageSize, name, stationLevel, orgType, enabled);
        return Result.ok().put("data", p);
    }

    @Operation(summary = "全部规则（启用排前）")
    @GetMapping("/all")
    public Result all() {
        List<SubsidyRule> list = subsidyRuleService.listAll();
        return Result.ok().put("data", list);
    }

    @Operation(summary = "规则详情")
    @GetMapping("/{id}")
    public Result detail(@PathVariable("id") Long id) {
        try {
            return Result.ok().put("data", subsidyRuleService.detail(id));
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }

    @Operation(summary = "保存规则（id 空=新增，非空=更新；启用时做互斥校验）")
    @PostMapping("")
    public Result save(@RequestBody(required = false) SubsidyRuleDTO dto) {
        try {
            boolean update = dto != null && dto.getId() != null;
            SubsidyRule rule = update
                    ? subsidyRuleService.update(dto, operatorId())
                    : subsidyRuleService.save(dto, operatorId());
            return Result.ok().put("data", rule);
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }

    @Operation(summary = "删除规则（被结算单引用时拒绝）")
    @DeleteMapping("/{id}")
    public Result remove(@PathVariable("id") Long id) {
        try {
            return subsidyRuleService.remove(id) ? Result.ok() : Result.error(400, "删除失败");
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }
}
