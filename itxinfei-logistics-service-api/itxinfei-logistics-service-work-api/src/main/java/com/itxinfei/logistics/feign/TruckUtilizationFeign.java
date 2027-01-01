package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 车辆利用率内部 Feign（《79》卡 E ④ RPT-06），对接 itxinfei-logistics-work /work/truck-utilization。
 *
 * <p>日期走 String（yyyy-MM-dd），由 itxinfei-logistics-work 侧绑定为 LocalDate。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-15
 */
@FeignClient(name = "itxinfei-logistics-work")
@Hidden
public interface TruckUtilizationFeign {

    /** 按车辆聚合趟次、空载趟次与空驶趟次率。 */
    @GetMapping("work/truck-utilization/report")
    Result report(@RequestParam(value = "startDate", required = false) String startDate,
                  @RequestParam(value = "endDate", required = false) String endDate);
}
