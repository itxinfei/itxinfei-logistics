package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.SubsidySettlementFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 补贴月结 Feign 熔断降级（111）
 */
@Slf4j
@Component
public class SubsidySettlementFeignFallback implements SubsidySettlementFeign {

    @Override
    public Result calculate(String month) {
        log.warn("远程调用 itxinfei-logistics-work 失败: settlement/subsidy.calculate(month={})", month);
        return Result.error("服务降级，补贴月结计算失败");
    }

    @Override
    public Result page(Integer page, Integer pageSize, String settleNo, Long orgId, Long ruleId,
                       Integer status, String statMonth) {
        log.warn("远程调用 itxinfei-logistics-work 失败: settlement/subsidy.page(settleNo={}, month={})",
                settleNo, statMonth);
        return Result.error("服务降级，补贴结算单分页失败");
    }

    @Override
    public Result detail(Long id) {
        log.warn("远程调用 itxinfei-logistics-work 失败: settlement/subsidy.detail(id={})", id);
        return Result.error("服务降级，补贴结算单详情失败");
    }

    @Override
    public Result approve(Long id, String auditRemark) {
        log.warn("远程调用 itxinfei-logistics-work 失败: settlement/subsidy.approve(id={})", id);
        return Result.error("服务降级，补贴结算单审核失败");
    }
}
