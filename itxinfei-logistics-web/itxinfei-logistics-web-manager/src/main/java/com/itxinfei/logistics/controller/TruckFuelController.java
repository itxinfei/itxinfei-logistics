package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.DTO.truck.TruckFuelDto;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.truck.TruckFuelFeign;
import com.itxinfei.logistics.util.FormValueParser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.Map;

/**
 * 管理端油耗登记与油耗报表（《79》卡 E ① RPT-02）—— 薄转发至 itxinfei-logistics-base，
 * 网关前缀 {@code /api/manager/truck-fuel}。
 *
 * <p>属于报表域（RPT），权限码用 {@code report:fuel:*}，与车辆基础档案的 {@code base:truck:*} 分开：
 * 看报表不需要改车档案，改油耗登记也不该顺带拿到档案写权限。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-15
 */
@RestController
@RequestMapping("truck-fuel")
@RequiredArgsConstructor
@Tag(name = "油耗报表")
public class TruckFuelController {

    private final TruckFuelFeign truckFuelFeign;

    @Operation(summary = "分页查询油耗登记")
    @GetMapping("/page")
    @SaCheckPermission("report:fuel:page")
    public PageResponse<TruckFuelDto> page(
            @RequestParam(value = "page", defaultValue = "1") Integer page,
            @RequestParam(value = "pageSize", defaultValue = "10") Integer pageSize,
            @RequestParam(value = "truckId", required = false) String truckId,
            @RequestParam(value = "startDate", required = false)
            @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate startDate,
            @RequestParam(value = "endDate", required = false)
            @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate endDate) {
        return truckFuelFeign.page(page, pageSize, truckId, startDate, endDate);
    }

    /**
     * 油耗报表：按车辆聚合区间数据，返回 { rows, total, unit, collected }。
     * 无登记时 collected=false，前端显示"未采集"，不用 0 冒充。
     */
    @Operation(summary = "油耗报表（按车辆/车队聚合）")
    @GetMapping("/report")
    @SaCheckPermission("report:fuel:page")
    public Result report(
            @RequestParam("startDate") @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate startDate,
            @RequestParam("endDate") @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate endDate,
            @RequestParam(value = "truckId", required = false) String truckId,
            @RequestParam(value = "fleetId", required = false) String fleetId) {
        return truckFuelFeign.report(startDate, endDate, truckId, fleetId);
    }

    @Operation(summary = "新增油耗登记")
    @PostMapping
    @SaCheckPermission("report:fuel:edit")
    public Result save(@RequestBody Map<String, Object> body) {
        return Result.ok().put("data", truckFuelFeign.save(toDto(body)));
    }

    @Operation(summary = "修改油耗登记")
    @PutMapping("/{id}")
    @SaCheckPermission("report:fuel:edit")
    public Result update(@PathVariable("id") String id, @RequestBody Map<String, Object> body) {
        return Result.ok().put("data", truckFuelFeign.update(id, toDto(body)));
    }

    @Operation(summary = "删除油耗登记")
    @DeleteMapping("/{id}")
    @SaCheckPermission("report:fuel:edit")
    public Result delete(@PathVariable("id") String id) {
        return truckFuelFeign.delete(id);
    }

    /**
     * 前端表单字段 → DTO（日期按 yyyy-MM-dd 字符串转 LocalDate）。
     */
    private TruckFuelDto toDto(Map<String, Object> body) {
        TruckFuelDto dto = new TruckFuelDto();
        dto.setTruckId(FormValueParser.str(body.get("truckId")));
        dto.setFuelDate(FormValueParser.localDate(body.get("fuelDate"), "加油日期"));
        dto.setMileage(FormValueParser.decimal(body.get("mileage"), "里程"));
        dto.setFuelVolume(FormValueParser.decimal(body.get("fuelVolume"), "加油量"));
        dto.setAmount(FormValueParser.decimal(body.get("amount"), "金额"));
        dto.setSource(FormValueParser.integer(body.get("source"), "数据来源"));
        dto.setRemark(FormValueParser.str(body.get("remark")));
        return dto;
    }
}
