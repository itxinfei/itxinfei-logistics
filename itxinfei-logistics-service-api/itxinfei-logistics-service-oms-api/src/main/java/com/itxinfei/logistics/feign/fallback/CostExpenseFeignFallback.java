package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.CostExpenseFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 成本票据 Feign 熔断降级（C23）：一律返回失败，由 BFF 统一提示。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-27
 */
@Slf4j
@Component
public class CostExpenseFeignFallback implements CostExpenseFeign {

    @Override
    public Result page(Integer page, Integer pageSize, String status, String costType,
                       String collectStatus, String plateNo, String keyword,
                       String beginTime, String endTime) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: costExpense.page(status={},type={})", status, costType);
        return Result.error("服务降级，成本票据查询失败");
    }

    @Override
    public Result submit(Map<String, Object> body) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: costExpense.submit(billNo={})",
                body == null ? null : body.get("billNo"));
        return Result.error("服务降级，成本票据登记失败，请稍后重试");
    }

    @Override
    public Result importRows(Map<String, Object> body) {
        int size = 0;
        if (body != null && body.get("rows") instanceof java.util.List<?> list) {
            size = list.size();
        }
        log.warn("远程调用 itxinfei-logistics-oms 失败: costExpense.importRows(size={})", size);
        return Result.error("服务降级，成本票据导入失败，请稍后重试");
    }

    @Override
    public Result approve(Long id, Map<String, Object> body) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: costExpense.approve(id={})", id);
        return Result.error("服务降级，审核通过失败，请稍后重试");
    }

    @Override
    public Result reject(Long id, Map<String, Object> body) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: costExpense.reject(id={})", id);
        return Result.error("服务降级，驳回失败，请稍后重试");
    }

    @Override
    public Result linkTask(Long id, Map<String, Object> body) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: costExpense.linkTask(id={})", id);
        return Result.error("服务降级，补关联趟次失败，请稍后重试");
    }
}
