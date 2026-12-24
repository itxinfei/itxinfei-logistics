package com.itxinfei.logistics.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.IdConverter;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.ChargeRule;
import com.itxinfei.logistics.service.ChargeRuleService;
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

import java.util.Map;

/**
 * 计费规则维护内部接口（P1：Drools 规则后台可管）。
 *
 * <p>数据/服务层，网关无 /api/oms 路由；对外由 itxinfei-logistics-web-manager 聚合
 * {@code /api/manager/charge-rule/*} 暴露（见 ChargeRuleFeign）。</p>
 *
 * <p>保存与删除后自动重载 Drools 容器，响应里带 {@code reloaded} 与编译失败原因，
 * 避免出现"规则已存库但运行期没生效"的黑箱。</p>
 */
@Slf4j
@RestController
@RequestMapping("charge-rule")
@Tag(name = "计费规则维护")
public class ChargeRuleController {

    @Autowired
    private ChargeRuleService chargeRuleService;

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

    @Operation(summary = "分页查询（不含脚本全文）")
    @GetMapping("/page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "ruleKey", required = false) String ruleKey,
                       @RequestParam(value = "keyword", required = false) String keyword) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        Page<Map<String, Object>> p = chargeRuleService.page(page, pageSize, ruleKey, keyword);
        return Result.ok().put("data", p);
    }

    @Operation(summary = "规则详情（含脚本全文）")
    @GetMapping("/{id}")
    public Result detail(@PathVariable("id") Long id) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        ChargeRule rule = chargeRuleService.detail(id);
        if (rule == null) {
            return Result.error(404, "规则不存在或已删除");
        }
        return Result.ok().put("data", rule);
    }

    @Operation(summary = "新增/修改规则并热重载")
    @PostMapping
    public Result save(@RequestBody ChargeRule rule) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            Map<String, Object> saved = chargeRuleService.save(rule, currentOperator());
            return Result.ok().put("data", saved);
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        } catch (Exception e) {
            log.error("计费规则保存失败", e);
            return Result.error(500, "规则保存失败，请稍后再试");
        }
    }

    @Operation(summary = "删除规则并热重载")
    @PostMapping("/{id}/delete")
    public Result delete(@PathVariable("id") Long id) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        boolean ok = chargeRuleService.delete(id);
        return ok ? Result.ok() : Result.error(400, "删除失败：规则不存在或已删除");
    }

    @Operation(summary = "重新加载 Drools 规则")
    @PostMapping("/reload")
    public Result reload() {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        boolean ok = chargeRuleService.reload();
        return ok
                ? Result.ok().put("data", Map.of("reloaded", true))
                : Result.error(400, "重载失败：规则为空或脚本编译未通过，自动计费当前处于降级状态");
    }
}