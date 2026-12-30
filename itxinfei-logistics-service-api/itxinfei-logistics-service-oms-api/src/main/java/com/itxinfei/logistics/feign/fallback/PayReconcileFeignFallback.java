package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.PayReconcileFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 渠道对账文件导入与差异比对 Feign 熔断降级（PAY-04，《138》）。
 */
@Slf4j
@Component
public class PayReconcileFeignFallback implements PayReconcileFeign {

    private static final String UNavailable = "渠道对账服务不可用";

    @Override
    public Result importRows(Map<String, Object> body) {
        log.warn("远程调用 itxinfei-logistics-oms 对账文件导入失败");
        return Result.error(500, UNavailable);
    }

    @Override
    public Result page(Integer page, Integer pageSize, String channel, Integer status,
                       String beginDate, String endDate, String keyword) {
        log.warn("远程调用 itxinfei-logistics-oms 对账批次分页失败");
        return Result.error(500, UNavailable);
    }

    @Override
    public Result detail(Long id) {
        log.warn("远程调用 itxinfei-logistics-oms 对账批次详情失败: id={}", id);
        return Result.error(500, UNavailable);
    }

    @Override
    public Result details(Long id, Integer page, Integer pageSize, Integer matchStatus, String keyword) {
        log.warn("远程调用 itxinfei-logistics-oms 对账明细分页失败: id={}", id);
        return Result.error(500, UNavailable);
    }

    @Override
    public Result confirm(Long id, Map<String, Object> body) {
        log.warn("远程调用 itxinfei-logistics-oms 对账确认核对失败: id={}", id);
        return Result.error(500, UNavailable);
    }
}
