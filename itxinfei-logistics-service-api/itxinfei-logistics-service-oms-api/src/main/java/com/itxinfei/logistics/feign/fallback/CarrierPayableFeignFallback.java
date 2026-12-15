package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.CarrierPayableFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 承运商应付 Feign 熔断降级
 *
 * <p>应付归集属对账底座，缺一条会让承运商账对不上，所以降级要留明确告警，
 * 便于事后按运输任务补生成（generate 幂等，可安全重放）。</p>
 */
@Slf4j
@Component
public class CarrierPayableFeignFallback implements CarrierPayableFeign {

    @Override
    public Result generate(Long tranOrderId, Long carrierId, Long truckId) {
        log.warn("[承运商应付降级] oms 不可用，运输任务[{}]承运商[{}]应付未生成，需事后补生成",
                tranOrderId, carrierId);
        return Result.error("服务降级，承运商应付生成失败");
    }

    @Override
    public Result page(Integer page, Integer pageSize, String payableNo, Long carrierId, Integer status) {
        log.warn("[承运商应付降级] oms 不可用，page(page={}, pageSize={}, payableNo={}, carrierId={}, status={})",
                page, pageSize, payableNo, carrierId, status);
        return Result.error("服务降级，承运商应付列表获取失败");
    }

    @Override
    public Result confirm(Long id, String remark) {
        log.warn("[承运商应付降级] oms 不可用，confirm(id={})", id);
        return Result.error("服务降级，承运商应付确认失败");
    }

    @Override
    public Result writeOff(Long id) {
        log.warn("[承运商应付降级] oms 不可用，writeOff(id={})", id);
        return Result.error("服务降级，承运商应付核销失败");
    }
}
