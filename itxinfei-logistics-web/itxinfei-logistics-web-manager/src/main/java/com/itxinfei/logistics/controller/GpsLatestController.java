package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.event.GpsLocationUpdatedEvent;
import com.itxinfei.logistics.feign.GpsTraceFeign;
import com.itxinfei.logistics.service.GpsSseBroadcaster;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * SSE 不可用时的最新位置批量降级端点（《89》§4.2 / 《134》拍板 3）。
 *
 * <p>网关 {@code /api/gps/**} → web-manager（StripPrefix=1），下游 {@code /gps/latest-batch}。
 * 与 netty 设备协议面 {@code /api/netty-service/trace/latestAll} 分开：本端点属 BFF 业务面，
 * 按 truckIds 过滤并输出统一字段，供前端 Pinia store 10s 轮询兜底。</p>
 */
@Slf4j
@RestController
@RequiredArgsConstructor
@Tag(name = "实时 GPS 降级查询")
@RequestMapping("gps")
public class GpsLatestController {

    /** 单次最多查询车辆数 */
    public static final int MAX_TRUCKS = 100;

    private final GpsTraceFeign gpsTraceFeign;
    private final GpsSseBroadcaster gpsSseBroadcaster;

    @Operation(summary = "按车辆 ID 批量取最新位置（SSE 降级兜底，10s 轮询）")
    @GetMapping("/latest-batch")
    public Result latestBatch(@RequestParam(value = "truckIds", required = false) String truckIds) {
        Set<Long> ids = parseTruckIds(truckIds);
        if (ids.isEmpty()) {
            // 前端未订阅任何车辆时不传参（vehicleLocation.ts：subscribedTrucks 为空则 params=undefined），
            // 此时无可查车辆，返回空列表而非 400——降级轮询本身允许无数据。
            return Result.ok().put("data", List.of()).put("source", "none");
        }
        if (ids.size() > MAX_TRUCKS) {
            return Result.error(400, "单次最多查询 " + MAX_TRUCKS + " 辆车");
        }
        try {
            Result response = gpsTraceFeign.latestAll(null, null);
            Object data = response == null ? null : response.get("data");
            if (response != null && Integer.valueOf(0).equals(response.get("code")) && data instanceof List<?> rows) {
                List<Map<String, Object>> items = new ArrayList<>();
                for (Object row : rows) {
                    if (!(row instanceof Map<?, ?> map)) {
                        continue;
                    }
                    Long businessId = toLong(map.get("businessId"));
                    if (businessId == null || !ids.contains(businessId)) {
                        continue;
                    }
                    Map<String, Object> item = new HashMap<>();
                    item.put("truckId", businessId);
                    item.put("lng", map.get("longitude"));
                    item.put("lat", map.get("latitude"));
                    item.put("bd09Lng", map.get("bd09Lng"));
                    item.put("bd09Lat", map.get("bd09Lat"));
                    item.put("licensePlate", map.get("licensePlate"));
                    item.put("locateTime", map.get("reportTime"));
                    items.add(item);
                }
                return Result.ok().put("data", items).put("source", "db");
            }
        } catch (Exception e) {
            log.warn("[GPS降级] Feign 查最新位置失败，回落进程内最近一帧: {}", e.getMessage());
        }
        List<Map<String, Object>> items = new ArrayList<>();
        Collection<GpsLocationUpdatedEvent> latest = gpsSseBroadcaster.latestOf(ids);
        for (GpsLocationUpdatedEvent event : latest) {
            Map<String, Object> item = new HashMap<>();
            item.put("truckId", event.truckId());
            item.put("lng", event.lng());
            item.put("lat", event.lat());
            item.put("licensePlate", event.licensePlate());
            item.put("locateTime", event.locateTime());
            items.add(item);
        }
        return Result.ok().put("data", items).put("source", "memory");
    }

    private static Set<Long> parseTruckIds(String truckIds) {
        Set<Long> ids = new HashSet<>();
        if (truckIds == null || truckIds.isBlank()) {
            return ids;
        }
        for (String part : truckIds.split(",")) {
            Long id = toLong(part.trim());
            if (id != null) {
                ids.add(id);
            }
        }
        return ids;
    }

    private static Long toLong(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return value instanceof Number ? ((Number) value).longValue() : Long.parseLong(value.toString().trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
