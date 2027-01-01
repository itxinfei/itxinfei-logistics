package com.itxinfei.logistics.feign.truck;

import com.itxinfei.logistics.DTO.truck.TruckFuelDto;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.common.utils.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.LocalDate;

/**
 * 车辆油耗登记与油耗报表 Feign（《79》卡 E ① RPT-02）。
 *
 * <p>Spring Cloud 2025 OpenFeign 禁止接口级 {@code @RequestMapping}，前缀下沉到方法路径。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-15
 */
@FeignClient(name = "itxinfei-logistics-base")
@io.swagger.v3.oas.annotations.Hidden
public interface TruckFuelFeign {

    /** 分页查询油耗登记。 */
    @GetMapping("base/truck-fuel/page")
    PageResponse<TruckFuelDto> page(
            @RequestParam(name = "page") Integer page,
            @RequestParam(name = "pageSize") Integer pageSize,
            @RequestParam(name = "truckId", required = false) String truckId,
            @RequestParam(name = "startDate", required = false)
            @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate startDate,
            @RequestParam(name = "endDate", required = false)
            @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate endDate);

    /** 新增油耗登记。 */
    @PostMapping("base/truck-fuel")
    TruckFuelDto save(@RequestBody TruckFuelDto dto);

    /** 修改油耗登记。 */
    @PutMapping("base/truck-fuel/{id}")
    TruckFuelDto update(@PathVariable(name = "id") String id, @RequestBody TruckFuelDto dto);

    /** 删除油耗登记（逻辑删除）。 */
    @DeleteMapping("base/truck-fuel/{id}")
    Result delete(@PathVariable(name = "id") String id);

    /**
     * 油耗报表：按车辆聚合区间数据 + 区间总体汇总。
     */
    @GetMapping("base/truck-fuel/report")
    Result report(
            @RequestParam(name = "startDate") @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate startDate,
            @RequestParam(name = "endDate") @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate endDate,
            @RequestParam(name = "truckId", required = false) String truckId,
            @RequestParam(name = "fleetId", required = false) String fleetId);
}
