package com.itxinfei.logistics.feign.truck;

import com.itxinfei.logistics.DTO.truck.TruckMaintenanceDto;
import com.itxinfei.logistics.DTO.truck.TruckMaintenanceDueDto;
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
import java.util.List;

/**
 * 车辆维保/保险/违章登记 Feign（CMP，见《81》T3）。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-09
 */
@FeignClient(name = "itxinfei-logistics-base")
// 2026-10-10：Spring Cloud 2025 OpenFeign 禁止接口级 @RequestMapping，前缀下沉到各方法路径（URL 不变）
@io.swagger.v3.oas.annotations.Hidden
public interface TruckMaintenanceFeign {

    /**
     * 分页查询登记记录。
     */
    @GetMapping("base/truck-maintenance/page")
    PageResponse<TruckMaintenanceDto> page(
            @RequestParam(name = "page") Integer page,
            @RequestParam(name = "pageSize") Integer pageSize,
            @RequestParam(name = "truckId", required = false) String truckId,
            @RequestParam(name = "type", required = false) Integer type,
            @RequestParam(name = "startDate", required = false)
            @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate startDate,
            @RequestParam(name = "endDate", required = false)
            @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate endDate);

    /**
     * 新增登记记录。
     */
    @PostMapping("base/truck-maintenance")
    TruckMaintenanceDto save(@RequestBody TruckMaintenanceDto dto);

    /**
     * 修改登记记录。
     */
    @PutMapping("base/truck-maintenance/{id}")
    TruckMaintenanceDto update(@PathVariable(name = "id") String id, @RequestBody TruckMaintenanceDto dto);

    /**
     * 删除登记记录（逻辑删除）。
     */
    @DeleteMapping("base/truck-maintenance/{id}")
    Result delete(@PathVariable(name = "id") String id);

    /**
     * 车辆维保频次（《79》卡 E ④ RPT-06）：按车辆统计维保次数与费用，只算 type=1 维保。
     */
    @GetMapping("base/truck-maintenance/frequency")
    Result frequency(@RequestParam(name = "startDate", required = false)
                     @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate startDate,
                     @RequestParam(name = "endDate", required = false)
                     @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate endDate);

    /**
     * 按车辆ID批量取每车最近一条维保/保险的下次到期日（CMP-03③ 配载禁派装配用）。
     *
     * <p>type：1 维保 / 2 保险；每车每类型只返回最新登记的一条；
     * 无登记的车辆不出现在结果中（装配侧视为未登记，不拦截）。</p>
     */
    @GetMapping("base/truck-maintenance/latest-due")
    List<TruckMaintenanceDueDto> latestDue(@RequestParam(name = "truckIds") List<String> truckIds);
}
