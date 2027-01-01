package com.itxinfei.logistics.feign.kpi;

import com.itxinfei.logistics.common.utils.Result;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 运营度量日快照内部 Feign（批 0 · 0.1 埋点），对接 itxinfei-logistics-base /base/ops-kpi。
 *
 * <p>聚合与落库都在 base（度量读模型独占写路径），BFF 只读；月报由 BFF 转给前端。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@FeignClient(name = "itxinfei-logistics-base")
@Hidden
public interface OpsKpiDayFeign {

    /** 按条件查日快照。 */
    @GetMapping("base/ops-kpi/day")
    Result day(@RequestParam(value = "tenantId", required = false) String tenantId,
               @RequestParam(value = "startDate", required = false) String startDate,
               @RequestParam(value = "endDate", required = false) String endDate,
               @RequestParam(value = "metricCode", required = false) String metricCode);

    /** 月度运营基线报表（月报）。 */
    @GetMapping("base/ops-kpi/report")
    Result report(@RequestParam(value = "tenantId", required = false) String tenantId,
                  @RequestParam(value = "month", required = false) String month);

    /** 触发某日聚合（覆盖式，幂等；供补数/冒烟用，等价于 Job 带参执行）。 */
    @PostMapping("base/ops-kpi/aggregate")
    Result aggregate(@RequestParam(value = "statDate", required = false) String statDate);

    /** 上报客户查单事件（度量埋点，web-customer 查单链异步调用；失败不影响查单主流程）。 */
    @PostMapping("base/ops-kpi/trace-query")
    Result traceQuery(@RequestParam("orderId") String orderId,
                      @RequestParam(value = "success", defaultValue = "true") Boolean success,
                      @RequestParam(value = "channel", required = false) String channel,
                      @RequestParam(value = "failReason", required = false) String failReason);
}
