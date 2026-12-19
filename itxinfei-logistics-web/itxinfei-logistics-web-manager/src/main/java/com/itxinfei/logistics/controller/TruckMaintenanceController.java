package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.DTO.truck.TruckMaintenanceDto;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.truck.TruckMaintenanceFeign;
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
 * 管理端车辆维保/保险/违章登记（CMP，见《81》T3）—— 薄转发至 itxinfei-logistics-base，
 * 网关前缀 /api/manager/truck-maintenance。
 *
 * @author itxinfei
 * @since 2026-12-09
 */
@RestController
@RequestMapping("truck-maintenance")
@RequiredArgsConstructor
@Tag(name = "车辆维保/保险/违章登记")
public class TruckMaintenanceController {

    private final TruckMaintenanceFeign truckMaintenanceFeign;

    @Operation(summary = "分页查询登记记录")
    @GetMapping("/page")
    @SaCheckPermission("base:maintenance:page")
    public PageResponse<TruckMaintenanceDto> page(
            @RequestParam(value = "page", defaultValue = "1") Integer page,
            @RequestParam(value = "pageSize", defaultValue = "10") Integer pageSize,
            @RequestParam(value = "truckId", required = false) String truckId,
            @RequestParam(value = "type", required = false) Integer type,
            @RequestParam(value = "startDate", required = false)
            @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate startDate,
            @RequestParam(value = "endDate", required = false)
            @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate endDate) {
        return truckMaintenanceFeign.page(page, pageSize, truckId, type, startDate, endDate);
    }

    @Operation(summary = "新增登记记录")
    @PostMapping
    @SaCheckPermission("base:maintenance:save")
    public Result save(@RequestBody Map<String, Object> body) {
        return Result.ok().put("data", truckMaintenanceFeign.save(toDto(body)));
    }

    @Operation(summary = "修改登记记录")
    @PutMapping("/{id}")
    @SaCheckPermission("base:maintenance:save")
    public Result update(@PathVariable("id") String id, @RequestBody Map<String, Object> body) {
        TruckMaintenanceDto dto = toDto(body);
        return Result.ok().put("data", truckMaintenanceFeign.update(id, dto));
    }

    @Operation(summary = "删除登记记录")
    @DeleteMapping("/{id}")
    @SaCheckPermission("base:maintenance:delete")
    public Result delete(@PathVariable("id") String id) {
        return truckMaintenanceFeign.delete(id);
    }

    /**
     * 前端表单字段 → DTO（保留 date 字符串，由 base 侧反序列化为 LocalDate）。
     */
    private TruckMaintenanceDto toDto(Map<String, Object> body) {
        TruckMaintenanceDto dto = new TruckMaintenanceDto();
        dto.setTruckId(asString(body.get("truckId")));
        dto.setType(asInteger(body.get("type")));
        dto.setItem(asString(body.get("item")));
        dto.setRecordDate(asLocalDate(body.get("recordDate")));
        dto.setNextDate(asLocalDate(body.get("nextDate")));
        dto.setAmount(asBigDecimal(body.get("amount")));
        dto.setRemark(asString(body.get("remark")));
        return dto;
    }

    private String asString(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private Integer asInteger(Object value) {
        if (value == null) {
            return null;
        }
        return value instanceof Number number ? number.intValue() : Integer.valueOf(String.valueOf(value));
    }

    private java.time.LocalDate asLocalDate(Object value) {
        String text = asString(value);
        return text == null || text.isBlank() ? null : java.time.LocalDate.parse(text);
    }

    private java.math.BigDecimal asBigDecimal(Object value) {
        if (value == null) {
            return null;
        }
        return value instanceof Number number
                ? java.math.BigDecimal.valueOf(number.doubleValue())
                : new java.math.BigDecimal(String.valueOf(value));
    }
}
