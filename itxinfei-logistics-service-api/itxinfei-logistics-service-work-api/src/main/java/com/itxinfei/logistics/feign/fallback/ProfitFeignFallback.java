package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.ProfitFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 利润查询 Feign 熔断降级
 */
@Slf4j
@Component
public class ProfitFeignFallback implements ProfitFeign {

    @Override
    public Result taskProfit(Long taskId) {
        log.warn("远程调用 itxinfei-logistics-work 失败: taskProfit(taskId={})", taskId);
        return Result.error("服务降级，趟利润查询失败");
    }

    @Override
    public Result orderProfit(Long orderId) {
        log.warn("远程调用 itxinfei-logistics-work 失败: orderProfit(orderId={})", orderId);
        return Result.error("服务降级，订单利润查询失败");
    }

    @Override
    public Result summary() {
        log.warn("远程调用 itxinfei-logistics-work 失败: summary()");
        return Result.error("服务降级，利润汇总查询失败");
    }

    @Override
    public Result ranking() {
        log.warn("远程调用 itxinfei-logistics-work 失败: ranking()");
        return Result.error("服务降级，利润排行查询失败");
    }

    @Override
    public Result allocateTask(Long taskId, Map<String, Object> body) {
        log.warn("远程调用 itxinfei-logistics-work 失败: allocateTask(taskId={})", taskId);
        return Result.error("服务降级，成本分摊重算失败");
    }

    @Override
    public Result listTaskAllocation(Long taskId) {
        log.warn("远程调用 itxinfei-logistics-work 失败: listTaskAllocation(taskId={})", taskId);
        return Result.error("服务降级，趟分摊明细查询失败");
    }

    @Override
    public Result listOrderAllocation(Long orderId) {
        log.warn("远程调用 itxinfei-logistics-work 失败: listOrderAllocation(orderId={})", orderId);
        return Result.error("服务降级，订单分摊明细查询失败");
    }

    @Override
    public Result listShareConfig(Long taskId) {
        log.warn("远程调用 itxinfei-logistics-work 失败: listShareConfig(taskId={})", taskId);
        return Result.error("服务降级，分摊配置查询失败");
    }

    @Override
    public Result saveShareConfig(Map<String, Object> body) {
        log.warn("远程调用 itxinfei-logistics-work 失败: saveShareConfig()");
        return Result.error("服务降级，分摊配置保存失败");
    }
}
