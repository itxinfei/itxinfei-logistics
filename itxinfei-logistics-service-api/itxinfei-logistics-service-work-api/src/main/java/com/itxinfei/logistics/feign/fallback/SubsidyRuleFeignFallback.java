package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.DTO.SubsidyRuleDTO;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.SubsidyRuleFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 补贴规则 Feign 熔断降级（111）
 */
@Slf4j
@Component
public class SubsidyRuleFeignFallback implements SubsidyRuleFeign {

    @Override
    public Result page(Integer page, Integer pageSize, String name, Integer stationLevel,
                       Integer orgType, Integer enabled) {
        log.warn("远程调用 itxinfei-logistics-work 失败: subsidy-rule.page(name={})", name);
        return Result.error("服务降级，补贴规则分页失败");
    }

    @Override
    public Result all() {
        log.warn("远程调用 itxinfei-logistics-work 失败: subsidy-rule.all");
        return Result.error("服务降级，补贴规则列表失败");
    }

    @Override
    public Result detail(Long id) {
        log.warn("远程调用 itxinfei-logistics-work 失败: subsidy-rule.detail(id={})", id);
        return Result.error("服务降级，补贴规则详情失败");
    }

    @Override
    public Result save(SubsidyRuleDTO dto) {
        log.warn("远程调用 itxinfei-logistics-work 失败: subsidy-rule.save(id={})",
                dto == null ? null : dto.getId());
        return Result.error("服务降级，补贴规则保存失败");
    }

    @Override
    public Result remove(Long id) {
        log.warn("远程调用 itxinfei-logistics-work 失败: subsidy-rule.remove(id={})", id);
        return Result.error("服务降级，补贴规则删除失败");
    }
}
