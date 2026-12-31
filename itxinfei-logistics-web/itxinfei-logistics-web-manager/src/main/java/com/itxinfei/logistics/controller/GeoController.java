package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.common.geo.DrivingRoute;
import com.itxinfei.logistics.common.geo.RouteCacheKey;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.service.geo.RouteService;
import cn.dev33.satoken.annotation.SaCheckPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;

/**
 * 地图服务代理（《100》A-02 + 《88》§3.3.1 分层缓存 / §SPEC-4.2 批量与精度），
 * 网关前缀 {@code /api/geo}（StripPrefix=1，下游落 {@code /geo/**}）。
 *
 * <p>百度服务端 AK 属第三方凭证，前端零接触；路线经 {@link RouteService}
 * 走 L1 Caffeine → L2 Redis → L3 百度 → Haversine 直线降级，AK 不出内网。</p>
 *
 * <p><b>端点口径（2026-12-28 拍板 2）</b>：扩既有 {@code GET /api/geo/route} 支持
 * {@code strategy}/{@code precision}，只新增 {@code POST /api/geo/driving-route/batch}，
 * 不新增同域双名端点。</p>
 */
@Slf4j
@RestController
@RequiredArgsConstructor
@Tag(name = "地图服务代理")
@RequestMapping("geo")
public class GeoController {

    /** 批量路线单次上限（《88》§SPEC-4.2） */
    public static final int BATCH_LIMIT = 10;

    private final RouteService routeService;

    /** 驾车路线批量入参对 */
    @Data
    public static class RoutePair {
        private String origin;
        private String destination;
        private String waypoints;
    }

    /** 批量路线逐条出参（单条失败不拖垮整批） */
    @Data
    public static class BatchRouteItem {
        private String origin;
        private String destination;
        private DrivingRoute route;
        private Boolean fallback = false;
        private String error;
    }

    /**
     * 驾车路线代理（单条）。
     *
     * @param origin      起点 {@code "lng,lat"}（WGS84）
     * @param destination 终点 {@code "lng,lat"}（WGS84）
     * @param waypoints   途经点 {@code "lng,lat|lng,lat"}，可空
     * @param strategy    策略（预留，当前百度 directionlite 仅默认驾车；参与缓存 key 隔离）
     * @param precision   缓存精度：3=公开 0.001°（默认），4=M7 轨迹段间 0.0001°
     */
    @Operation(summary = "驾车路线（L1/L2 缓存 + 限流熔断 + 直线降级，百度 AK 不下发）")
    @SaCheckPermission("geo:route:query")
    @GetMapping("/route")
    public Result route(@RequestParam("origin") String origin,
                        @RequestParam("destination") String destination,
                        @RequestParam(value = "waypoints", required = false) String waypoints,
                        @RequestParam(value = "strategy", required = false) String strategy,
                        @RequestParam(value = "precision", required = false, defaultValue = "3") Integer precision) {
        if (StringUtils.isBlank(origin) || StringUtils.isBlank(destination)) {
            return Result.error(400, "起点与终点坐标不能为空");
        }
        String via = StringUtils.isBlank(waypoints) ? null : waypoints.trim();
        try {
            String key = cacheKey(origin.trim(), destination.trim(), via, precision, strategy);
            DrivingRoute route = routeService.route(key, origin.trim(), destination.trim(), via);
            return Result.ok().put("data", route);
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        } catch (Exception e) {
            // N-4（《141》A 方案）：与批量端点同构——服务层异常在 controller 层再兜一次直线近似，
            // 返回 200 + isFallback=true（几何仅用于展示，禁用于计费/里程考核/SLA）；近似本身不可用才回落 5000。
            log.warn("[地图代理] 路线获取失败，转直线近似 origin={} destination={} waypoints={}", origin, destination, via, e);
            try {
                DrivingRoute fallback = RouteCacheKey.straightLineFallback(origin.trim(), destination.trim());
                return Result.ok().put("data", fallback);
            } catch (IllegalArgumentException parseEx) {
                return Result.error(5000, "地图服务不可用，请稍后重试");
            }
        }
    }

    /**
     * 驾车路线批量代理（《88》§SPEC-4.2，上限 10 对，逐条降级、单条失败不拖垮整批）。
     */
    @Operation(summary = "驾车路线批量（上限 10 对，逐条降级）")
    @SaCheckPermission("geo:route:batch")
    @PostMapping("/driving-route/batch")
    public Result drivingRouteBatch(@RequestBody List<RoutePair> pairs,
                                    @RequestParam(value = "precision", required = false, defaultValue = "3") Integer precision) {
        if (pairs == null || pairs.isEmpty()) {
            return Result.error(400, "路线对列表不能为空");
        }
        if (pairs.size() > BATCH_LIMIT) {
            return Result.error(400, "单次批量路线最多 " + BATCH_LIMIT + " 对");
        }
        List<BatchRouteItem> items = new ArrayList<>(pairs.size());
        for (RoutePair pair : pairs) {
            BatchRouteItem item = new BatchRouteItem();
            item.setOrigin(pair == null ? null : pair.getOrigin());
            item.setDestination(pair == null ? null : pair.getDestination());
            if (pair == null || StringUtils.isBlank(pair.getOrigin()) || StringUtils.isBlank(pair.getDestination())) {
                item.setError("起点与终点坐标不能为空");
                items.add(item);
                continue;
            }
            String origin = pair.getOrigin().trim();
            String destination = pair.getDestination().trim();
            String via = StringUtils.isBlank(pair.getWaypoints()) ? null : pair.getWaypoints().trim();
            try {
                String key = cacheKey(origin, destination, via, precision, null);
                DrivingRoute route = routeService.route(key, origin, destination, via);
                item.setRoute(route);
                item.setFallback(Boolean.TRUE.equals(route.getIsFallback()));
            } catch (IllegalArgumentException e) {
                item.setError(e.getMessage());
            } catch (Exception e) {
                log.warn("[地图代理] 批量单条失败 origin={} destination={}: {}", origin, destination, e.getMessage());
                try {
                    DrivingRoute fallback = RouteCacheKey.straightLineFallback(origin, destination);
                    item.setRoute(fallback);
                    item.setFallback(true);
                } catch (IllegalArgumentException parseEx) {
                    item.setError(parseEx.getMessage());
                }
            }
            items.add(item);
        }
        return Result.ok().put("data", items);
    }

    private static String cacheKey(String origin, String destination, String waypoints,
                                   Integer precision, String strategy) {
        String key = RouteCacheKey.of(origin, destination, waypoints,
                precision == null ? RouteCacheKey.PRECISION_PUBLIC : precision);
        if (StringUtils.isNotBlank(strategy)) {
            key = key + "_" + strategy.trim();
        }
        return key;
    }
}
