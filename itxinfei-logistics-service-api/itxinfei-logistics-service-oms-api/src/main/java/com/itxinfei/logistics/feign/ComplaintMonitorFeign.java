package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.fallback.ComplaintMonitorFeignFallback;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;

/**
 * 客服工单 SLA 监控与 KPI 补偿内部 Feign（C19，《86》§7.3）。
 *
 * <p>触发方：itxinfei-logistics-dispatch 的 XXL-Job 处理器 {@code complaintMonitorTask}
 * （执行器 appname=xinfei-dispatch）；业务实现在 itxinfei-logistics-oms。</p>
 */
@FeignClient(value = "itxinfei-logistics-oms", fallback = ComplaintMonitorFeignFallback.class,
        path = "/complaint/internal")
public interface ComplaintMonitorFeign {

    @PostMapping("/sla-monitor")
    Result slaMonitor();

    @PostMapping("/kpi-outbox/retry")
    Result retryKpiOutbox();
}
