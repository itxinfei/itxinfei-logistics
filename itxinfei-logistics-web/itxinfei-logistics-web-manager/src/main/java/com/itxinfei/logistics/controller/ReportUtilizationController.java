package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.DTO.truck.TruckDto;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.TruckUtilizationFeign;
import com.itxinfei.logistics.feign.truck.TruckFeign;
import com.itxinfei.logistics.feign.truck.TruckMaintenanceFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * RPT-06 车辆利用率（《79》卡 E ④）—— 管理端聚合层。
 *
 * <p>聚合三份数据，前端一次拿全：
 * <ol>
 *   <li>趟次与空驶趟次率：itxinfei-logistics-work（{@link TruckUtilizationFeign}）；</li>
 *   <li>维修频次与维修费用：itxinfei-logistics-base（{@link TruckMaintenanceFeign}）；</li>
 *   <li>车牌：itxinfei-logistics-base 车辆档案（{@link TruckFeign#findAll}），按 truckId 回填。</li>
 * </ol>
 * 为什么在 web-manager 拼：趟次在 work、维保在 base，两边各查各的表，BFF 只做 join，
 * 不把 base 的表结构渗进 work，也不给业务模块加跨域依赖。</p>
 *
 * <p>诚实留白：有效运营里程无数据源（work_task_transport 无 GPS 里程字段），返回 null，
 * 页面显示"未采集"，不进验收闸口（《79》卡 E 原文允许）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-15
 */
@RestController
@RequestMapping("report/truck-utilization")
@RequiredArgsConstructor
@Tag(name = "车辆利用率报表")
public class ReportUtilizationController {

    private final TruckUtilizationFeign truckUtilizationFeign;
    private final TruckMaintenanceFeign truckMaintenanceFeign;
    private final TruckFeign truckFeign;

    /**
     * 车辆利用率报表：趟次 / 空载趟次 / 空驶趟次率 + 维修频次 / 维修费用 + 车牌。
     *
     * @param startDate 起（含）yyyy-MM-dd，可空
     * @param endDate   止（含）yyyy-MM-dd，可空
     */
    @Operation(summary = "车辆利用率报表（趟次/空驶率/维修频次）")
    @GetMapping
    @SaCheckPermission("report:utilization:page")
    public Result report(@RequestParam(value = "startDate", required = false) String startDate,
                         @RequestParam(value = "endDate", required = false) String endDate) {
        Result workResult = truckUtilizationFeign.report(startDate, endDate);
        Result maintainResult = truckMaintenanceFeign.frequency(parseDate(startDate), parseDate(endDate));

        // Feign 降级/超时封装可能返回 null，统一判空取值，避免 NPE 落成 500
        List<Map<String, Object>> workRows = asRows(dataOf(workResult, "rows"));
        List<Map<String, Object>> maintainRows = asRows(dataOf(maintainResult, "rows"));

        // 维修频次按 truckId 建索引（base 侧 key 是 Long，Feign 反序列化为 Integer/Long，这里统一转字符串）
        Map<String, Map<String, Object>> maintainByTruck = new HashMap<>();
        for (Map<String, Object> row : maintainRows) {
            Object truckId = row.get("truckId");
            if (truckId != null) {
                maintainByTruck.put(String.valueOf(truckId), row);
            }
        }

        Map<String, String> plateMap = loadPlateMap();

        List<Map<String, Object>> rows = new ArrayList<>(workRows.size());
        for (Map<String, Object> workRow : workRows) {
            String truckId = String.valueOf(workRow.get("truckId"));
            Map<String, Object> maintainRow = maintainByTruck.get(truckId);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("truckId", truckId);
            row.put("truckPlate", plateMap.get(truckId));
            row.put("totalTrips", workRow.get("totalTrips"));
            row.put("emptyTrips", workRow.get("emptyTrips"));
            row.put("emptyRate", workRow.get("emptyRate"));
            // 维修频次：车队里有过维保记录的车有值；没有记录的车给 0 次（"没保养过"是可解释的 0，不是未采集）
            row.put("maintainCount", maintainRow == null ? 0 : maintainRow.get("count"));
            row.put("maintainAmount", maintainRow == null ? 0 : maintainRow.get("amount"));
            row.put("mileage", workRow.get("mileage"));
            rows.add(row);
        }

        Map<String, Object> vo = new LinkedHashMap<>();
        vo.put("rows", rows);
        vo.put("total", dataOf(workResult, "total"));
        vo.put("mileage", null);
        vo.put("collected", dataOf(workResult, "collected"));
        vo.put("maintainCollected", dataOf(maintainResult, "collected"));
        vo.put("scopeNote", dataOf(workResult, "scopeNote"));
        return Result.ok(vo);
    }

    /** Result 判空取值：Feign 返回 null 时统一按「无数据」处理 */
    private Object dataOf(Result result, String key) {
        return result == null ? null : result.get(key);
    }

    /** yyyy-MM-dd → LocalDate；空串/null 返回 null（Feign 侧按"不设边界"处理），格式错误返回 400 */
    private java.time.LocalDate parseDate(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return java.time.LocalDate.parse(text);
        } catch (Exception e) {
            throw new com.itxinfei.logistics.common.exception.XfException("日期格式不正确，应为 yyyy-MM-dd", 400);
        }
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> asRows(Object rows) {
        if (rows instanceof List<?> list) {
            return (List<Map<String, Object>>) list;
        }
        return List.of();
    }

    /** 车牌映射：车队规模有限，一次拉全量比逐车查划算 */
    private Map<String, String> loadPlateMap() {
        List<TruckDto> trucks = truckFeign.findAll(null, null);
        Map<String, String> map = new HashMap<>();
        if (trucks != null) {
            for (TruckDto truck : trucks) {
                if (truck.getId() != null) {
                    map.put(truck.getId(), truck.getLicensePlate());
                }
            }
        }
        return map;
    }
}
