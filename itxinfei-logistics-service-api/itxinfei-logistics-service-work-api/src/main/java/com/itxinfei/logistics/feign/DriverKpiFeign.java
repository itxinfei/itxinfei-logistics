package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;

/**
 * 司机绩效与末端时效内部 Feign（《79》卡 F ①③），对接 itxinfei-logistics-work。
 *
 * <p>三个能力：按月归集司机绩效、读快照、按任务批量取计划/实际到达时间
 * （第三个给 web-manager 组装承运商绩效用）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-15
 */
@FeignClient(name = "itxinfei-logistics-work")
@Hidden
public interface DriverKpiFeign {

    /** 按月重算司机绩效（覆盖式）。month 为空取当月。 */
    @PostMapping("work/driver-kpi/rebuild")
    Result rebuild(@RequestParam(value = "month", required = false) String month);

    /** 读司机绩效快照。 */
    @GetMapping("work/driver-kpi/page")
    Result page(@RequestParam(value = "page", required = false) Integer page,
                @RequestParam(value = "pageSize", required = false) Integer pageSize,
                @RequestParam(value = "month", required = false) String month,
                @RequestParam(value = "driverId", required = false) Long driverId);

    /** 按任务批量取计划/实际到达时间与所属运单。 */
    @GetMapping("work/driver-kpi/task-timeliness")
    Result taskTimeliness(@RequestParam(value = "taskIds", required = false) List<Long> taskIds);

    /** 末端时效分布（派件 接单→妥投）。 */
    @GetMapping("work/courier-timeliness/report")
    Result courierTimeliness(@RequestParam(value = "month", required = false) String month);
}
