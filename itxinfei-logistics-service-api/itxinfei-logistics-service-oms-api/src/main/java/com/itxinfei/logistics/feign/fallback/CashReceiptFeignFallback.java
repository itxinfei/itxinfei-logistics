package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.CashReceiptFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 线下现金收款 Feign 熔断降级（C18）：一律返回失败，由 BFF 按各自语义提示。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-25
 */
@Slf4j
@Component
public class CashReceiptFeignFallback implements CashReceiptFeign {

    @Override
    public Result submit(Map<String, Object> body) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: cashReceipt.submit(orderId={})",
                body == null ? null : body.get("orderId"));
        return Result.error("服务降级，收款上报失败，请稍后重试");
    }

    @Override
    public Result page(Integer page, Integer pageSize, Integer status, Long orderId, Long driverId) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: cashReceipt.page(status={},orderId={},driverId={})",
                status, orderId, driverId);
        return Result.error("服务降级，收款记录查询失败");
    }

    @Override
    public Result confirm(Map<String, Object> body) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: cashReceipt.confirm(id={})",
                body == null ? null : body.get("id"));
        return Result.error("服务降级，确认失败，请稍后重试");
    }

    @Override
    public Result dispute(Map<String, Object> body) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: cashReceipt.dispute(id={})",
                body == null ? null : body.get("id"));
        return Result.error("服务降级，争议操作失败，请稍后重试");
    }
}
