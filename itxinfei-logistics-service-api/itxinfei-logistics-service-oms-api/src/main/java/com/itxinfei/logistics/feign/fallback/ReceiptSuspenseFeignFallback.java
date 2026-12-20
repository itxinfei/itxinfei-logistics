package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.ReceiptSuspenseFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 回单挂账 Feign 熔断降级（FEAT-028）：一律返回失败，由调用方按各自语义处理。
 */
@Slf4j
@Component
public class ReceiptSuspenseFeignFallback implements ReceiptSuspenseFeign {

    @Override
    public Result blocking(Long orderId) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: receiptSuspense.blocking(orderId={})", orderId);
        return Result.error("服务降级，回单挂账查询失败");
    }

    @Override
    public Result register(Map<String, Object> body) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: receiptSuspense.register(orderId={})",
                body == null ? null : body.get("orderId"));
        return Result.error("服务降级，回单挂账登记失败");
    }

    @Override
    public Result page(Integer page, Integer pageSize, Integer status, Long orderId, String reason) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: receiptSuspense.page(page={},pageSize={},status={},orderId={})",
                page, pageSize, status, orderId);
        return Result.error("服务降级，回单挂账分页查询失败");
    }

    @Override
    public Result handle(Map<String, Object> body) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: receiptSuspense.handle(id={})",
                body == null ? null : body.get("id"));
        return Result.error("服务降级，回单挂账处理失败");
    }
}
