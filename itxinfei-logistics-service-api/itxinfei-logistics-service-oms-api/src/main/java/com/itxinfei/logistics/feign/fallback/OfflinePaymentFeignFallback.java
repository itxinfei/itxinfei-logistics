package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.OfflinePaymentFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 对公到账 Feign 熔断降级（C18-POD-09）：一律返回失败，由 BFF 统一提示。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-26
 */
@Slf4j
@Component
public class OfflinePaymentFeignFallback implements OfflinePaymentFeign {

    @Override
    public Result submit(Map<String, Object> body) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: offlinePayment.submit(receiptNo={})",
                body == null ? null : body.get("receiptNo"));
        return Result.error("服务降级，对公回单录款失败，请稍后重试");
    }

    @Override
    public Result settlementOptions() {
        log.warn("远程调用 itxinfei-logistics-oms 失败: offlinePayment.settlementOptions");
        return Result.error("服务降级，结算单列表查询失败");
    }

    @Override
    public Result page(Integer page, Integer pageSize, Integer status, Long settlementOrderId, String keyword) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: offlinePayment.page(status={},settlementOrderId={})",
                status, settlementOrderId);
        return Result.error("服务降级，对公到账记录查询失败");
    }

    @Override
    public Result bind(Long id, Map<String, Object> body) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: offlinePayment.bind(id={})", id);
        return Result.error("服务降级，关联结算单失败，请稍后重试");
    }

    @Override
    public Result confirm(Long id, Map<String, Object> body) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: offlinePayment.confirm(id={})", id);
        return Result.error("服务降级，核销失败，请稍后重试");
    }

    @Override
    public Result dispute(Long id, Map<String, Object> body) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: offlinePayment.dispute(id={})", id);
        return Result.error("服务降级，争议操作失败，请稍后重试");
    }
}
