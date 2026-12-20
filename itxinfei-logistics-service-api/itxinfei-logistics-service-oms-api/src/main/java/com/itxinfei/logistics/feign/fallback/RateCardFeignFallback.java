package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.RateCardFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 费率卡 Feign 熔断降级（FEAT-004）
 */
@Slf4j
@Component
public class RateCardFeignFallback implements RateCardFeign {

    @Override
    public Result page(Integer page, Integer pageSize, String keyword, Integer status, String receiverCityId) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: rate-card.page");
        return Result.error("服务降级，费率卡查询失败");
    }

    @Override
    public Result detail(Long id) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: rate-card.detail(id={})", id);
        return Result.error("服务降级，费率卡详情加载失败");
    }

    @Override
    public Result save(Map<String, Object> body) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: rate-card.save");
        return Result.error("服务降级，费率卡保存失败");
    }

    @Override
    public Result publish(Long id) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: rate-card.publish(id={})", id);
        return Result.error("服务降级，费率卡发布失败");
    }

    @Override
    public Result disable(Long id) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: rate-card.disable(id={})", id);
        return Result.error("服务降级，费率卡停用失败");
    }

    @Override
    public Result enable(Long id) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: rate-card.enable(id={})", id);
        return Result.error("服务降级，费率卡启用失败");
    }
}
