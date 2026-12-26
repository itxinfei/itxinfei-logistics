package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.ComplaintMonitorFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 客服工单 SLA / KPI 监控内部 Feign 熔断降级。
 */
@Slf4j
@Component
public class ComplaintMonitorFeignFallback implements ComplaintMonitorFeign {

    @Override
    public Result slaMonitor() {
        log.warn("远程调用 itxinfei-logistics-oms 失败: complaint.internal.slaMonitor");
        return Result.error("服务降级，工单 SLA 监控失败");
    }

    @Override
    public Result retryKpiOutbox() {
        log.warn("远程调用 itxinfei-logistics-oms 失败: complaint.internal.retryKpiOutbox");
        return Result.error("服务降级，工单 KPI 补偿失败");
    }
}
