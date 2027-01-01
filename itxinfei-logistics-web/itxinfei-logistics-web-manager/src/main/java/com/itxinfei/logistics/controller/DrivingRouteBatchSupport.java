package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.common.geo.DrivingRoute;
import com.itxinfei.logistics.common.geo.RouteCacheKey;
import com.itxinfei.logistics.service.geo.RouteService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * 驾车路线批量的唯一实现（《88》§SPEC-4.2 + 《93》§SPEC-3.5）。
 *
 * <p><b>为什么抽出来</b>：公开端点 {@code POST /api/geo/driving-route/batch}（前端直接调）与
 * M7 内部端点 {@code /internal/geo/driving-route/batch}（netty 轨迹纠偏逐段调用）是同一件事，
 * 必须共用一套「上限校验 + L1/L2/L3 分层取路 + 单条降级直线」逻辑，否则两条路径的缓存 key、
 * 限流口径、降级标记迟早漂移成两套语义。本类是唯一真源，两个 controller 只做参数适配。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Slf4j
public final class DrivingRouteBatchSupport {

    /** 批量路线单次上限（《88》§SPEC-4.2；公开与内部端点同口径） */
    public static final int MAX_BATCH_SIZE = 10;

    private DrivingRouteBatchSupport() {
    }

    /**
     * 逐对取路线：单条失败不拖垮整批，失败项降级直线或记录错误。
     *
     * @param routeService 路线服务（L1 Caffeine + L2 Redis + L3 百度）
     * @param pairs        路线对；空/null 由调用方先拒绝
     * @param precision    缓存精度：null 按公开 0.001°；M7 段间传 4（0.0001°≈11m）
     * @return 与入参等长的结果列表（顺序一致，失败项带 error 或 fallback 几何）
     */
    public static List<GeoController.BatchRouteItem> execute(RouteService routeService,
                                                             List<GeoController.RoutePair> pairs,
                                                             Integer precision) {
        List<GeoController.BatchRouteItem> items = new ArrayList<>(pairs.size());
        for (GeoController.RoutePair pair : pairs) {
            GeoController.BatchRouteItem item = new GeoController.BatchRouteItem();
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
        return items;
    }

    /** 缓存 key（与公开单条/批量端点同口径：途经点参与隔离，precision 只允许 3/4） */
    public static String cacheKey(String origin, String destination, String waypoints,
                                  Integer precision, String strategy) {
        String key = RouteCacheKey.of(origin, destination, waypoints,
                precision == null ? RouteCacheKey.PRECISION_PUBLIC : precision);
        if (StringUtils.isNotBlank(strategy)) {
            key = key + "_" + strategy.trim();
        }
        return key;
    }
}
