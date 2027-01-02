package com.itxinfei.logistics.service.impl;

import com.alibaba.fastjson2.JSON;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.itxinfei.logistics.DTO.TrackRouteVO;
import com.itxinfei.logistics.DTO.TrackSegmentVO;
import com.itxinfei.logistics.client.GeoRouteBatchClient;
import com.itxinfei.logistics.common.geo.DrivingRoute;
import com.itxinfei.logistics.common.geo.RouteCacheKey;
import com.itxinfei.logistics.common.gps.GpsPoint;
import com.itxinfei.logistics.common.gps.SimplifyLevel;
import com.itxinfei.logistics.common.gps.TraceSimplifier;
import com.itxinfei.logistics.config.GpsAlertSettings;
import com.itxinfei.logistics.entity.LocationRecord;
import com.itxinfei.logistics.entity.StayPoint;
import com.itxinfei.logistics.enums.BusinessType;
import com.itxinfei.logistics.service.ILocationRecordService;
import com.itxinfei.logistics.service.IStayPointService;
import com.itxinfei.logistics.service.ITrackService;
import com.itxinfei.logistics.utils.CoordDisplayFiller;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 轨迹纠偏实现（《93》§SPEC-3.5：缓存 + 批量 + 降级）。
 *
 * <p><b>三步</b>：① 拉原始点并按档位抽稀（{@link TraceSimplifier}）；② 相邻点成段，
 * 先整体查 L2 Redis（key 精度 0.0001°，与 web-manager 的 {@code route_seg:} 同一命名空间，
 * 两进程共享命中），未命中的段一次走内部批量端点（分批 ≤10、令牌桶限流）；
 * ③ 取路失败/超时/无实例的段降级直线并照常回写缓存（前端按 fallback 画虚线）。</p>
 *
 * <p><b>为什么不引 resilience4j/guava</b>：netty 只依赖 common，限流用 JDK 令牌桶
 * （见 {@link GeoRouteBatchClient}），与规格 §SPEC-3.5 的 5 次/秒口径一致。</p>
 *
 * <p><b>原始点上限</b>：{@value #MAX_RAW_POINTS} 条。回放时间范围过宽时截断并告警——
 * 不静默截断会让"轨迹断片"看起来像数据丢失；超过上限直接返回已取部分并在日志标明。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Slf4j
@Service
public class TrackServiceImpl implements ITrackService {

    /** 单次回放原始点上限（防止把几十万点搬进内存与响应体） */
    private static final int MAX_RAW_POINTS = 20_000;

    /** 段间路线 L2 TTL（24h，与 web-manager RouteClient 的 L2_TTL 同口径） */
    private static final Duration SEGMENT_CACHE_TTL = Duration.ofHours(24);

    private final ILocationRecordService locationRecordService;
    private final IStayPointService stayPointService;
    private final GeoRouteBatchClient geoRouteBatchClient;
    private final GpsAlertSettings gpsAlertSettings;

    /** Redis 模板：未引入 data-redis starter 时为 null，跳过缓存直接逐段取路 */
    @Autowired(required = false)
    private StringRedisTemplate redisTemplate;

    public TrackServiceImpl(ILocationRecordService locationRecordService,
                            IStayPointService stayPointService,
                            GeoRouteBatchClient geoRouteBatchClient,
                            GpsAlertSettings gpsAlertSettings) {
        this.locationRecordService = locationRecordService;
        this.stayPointService = stayPointService;
        this.geoRouteBatchClient = geoRouteBatchClient;
        this.gpsAlertSettings = gpsAlertSettings;
    }

    @Override
    public TrackRouteVO getTrackRoute(Long truckId, LocalDateTime start, LocalDateTime end, String simplifyLevel) {
        List<LocationRecord> raw = loadRawPoints(truckId, start, end);
        List<GpsPoint> points = toGpsPoints(raw);
        SimplifyLevel level = StringUtils.hasText(simplifyLevel) ? SimplifyLevel.ofName(simplifyLevel) : null;
        List<GpsPoint> simplified = level == null
                ? TraceSimplifier.smartSimplify(points, null)
                : TraceSimplifier.simplify(points, level);
        List<TrackSegmentVO> routePolyline = buildSegments(simplified);
        List<StayPoint> stays = stayPointService.listByTruck(String.valueOf(truckId), start, end);
        // 出口归一与既有轨迹端点同口径：lng/lat=WGS84、bd09Lng/bd09Lat=BD09
        CoordDisplayFiller.fill(raw);
        return new TrackRouteVO(routePolyline, stays, raw);
    }

    @Override
    public List<StayPoint> listStays(String truckId, LocalDateTime start, LocalDateTime end) {
        return stayPointService.listByTruck(truckId, start, end);
    }

    @Override
    public List<StayPoint> listStaysByOrderNo(String orderNo, LocalDateTime start, LocalDateTime end) {
        return stayPointService.listByOrderNo(orderNo, start, end);
    }

    @Override
    public StayPoint getStayDetail(Long id) {
        if (id == null) {
            return null;
        }
        return stayPointService.getById(id);
    }

    /**
     * 逐段取沿道路折线：两阶段（先查缓存收集未命中，再一次批量），单段失败降级直线。
     */
    private List<TrackSegmentVO> buildSegments(List<GpsPoint> simplified) {
        List<TrackSegmentVO> segments = new ArrayList<>();
        if (simplified.size() < 2) {
            return segments;
        }
        List<Integer> missIdx = new ArrayList<>();
        for (int i = 0; i < simplified.size() - 1; i++) {
            GpsPoint from = simplified.get(i);
            GpsPoint to = simplified.get(i + 1);
            DrivingRoute cached = readCache(segmentKey(from, to));
            if (cached != null && cached.getPolylinePoints() != null && !cached.getPolylinePoints().isEmpty()) {
                segments.add(new TrackSegmentVO(cached.getPolylinePoints(),
                        Boolean.TRUE.equals(cached.getIsFallback())));
            } else {
                segments.add(null);
                missIdx.add(i);
            }
        }
        if (missIdx.isEmpty()) {
            return segments;
        }
        int batchLimit = Math.min(GeoRouteBatchClient.MAX_BATCH_SIZE, gpsAlertSettings.trackRouteBatchLimit());
        List<double[][]> requests = new ArrayList<>(missIdx.size());
        List<String> keys = new ArrayList<>(missIdx.size());
        for (Integer index : missIdx) {
            GpsPoint from = simplified.get(index);
            GpsPoint to = simplified.get(index + 1);
            requests.add(new double[][]{{from.lng(), from.lat()}, {to.lng(), to.lat()}});
            keys.add(segmentKey(from, to));
        }
        List<GeoRouteBatchClient.SegmentResult> fetched =
                geoRouteBatchClient.fetchSegments(requests, batchLimit);
        for (int k = 0; k < missIdx.size(); k++) {
            int index = missIdx.get(k);
            GpsPoint from = simplified.get(index);
            GpsPoint to = simplified.get(index + 1);
            GeoRouteBatchClient.SegmentResult result = k < fetched.size() ? fetched.get(k) : null;
            if (result != null && result.points() != null && !result.points().isEmpty()) {
                writeCache(keys.get(k), result.points(), result.fallback());
                segments.set(index, new TrackSegmentVO(result.points(), result.fallback()));
            } else {
                // 降级直线（端点转 BD09，与 M1 出参同坐标系），并照常回写缓存
                List<List<Double>> fallback = safeFallbackPoints(from, to);
                writeCache(keys.get(k), fallback, true);
                segments.set(index, new TrackSegmentVO(fallback, true));
            }
        }
        return segments;
    }

    private List<LocationRecord> loadRawPoints(Long truckId, LocalDateTime start, LocalDateTime end) {
        LambdaQueryWrapper<LocationRecord> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(LocationRecord::getBusinessId, truckId)
                .eq(LocationRecord::getBusinessType, BusinessType.TRUCK.getCode());
        if (start != null) {
            wrapper.ge(LocationRecord::getReportTime, start);
        }
        if (end != null) {
            wrapper.le(LocationRecord::getReportTime, end);
        }
        wrapper.orderByAsc(LocationRecord::getReportTime);
        wrapper.last("limit " + MAX_RAW_POINTS);
        List<LocationRecord> records = locationRecordService.list(wrapper);
        if (records.size() >= MAX_RAW_POINTS) {
            log.warn("[轨迹纠偏] 原始点达到上限 {}，结果已被截断（请缩小时间范围重试）: truckId={}",
                    MAX_RAW_POINTS, truckId);
        }
        return records;
    }

    private static List<GpsPoint> toGpsPoints(List<LocationRecord> records) {
        List<GpsPoint> points = new ArrayList<>(records.size());
        for (LocationRecord record : records) {
            if (record.getLongitude() == null || record.getLatitude() == null
                    || record.getReportTime() == null) {
                continue;
            }
            points.add(new GpsPoint(record.getLongitude().doubleValue(),
                    record.getLatitude().doubleValue(), record.getReportTime()));
        }
        return points;
    }

    /** 段缓存 key（0.0001° 精度，与公开 API 的 0.001° 互不污染）；坐标非法返回 null（该段走降级） */
    private static String segmentKey(GpsPoint from, GpsPoint to) {
        try {
            return RouteCacheKey.of(from.lng() + "," + from.lat(), to.lng() + "," + to.lat(),
                    null, RouteCacheKey.PRECISION_SEGMENT);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private DrivingRoute readCache(String key) {
        if (redisTemplate == null || key == null) {
            return null;
        }
        try {
            String json = redisTemplate.opsForValue().get(key);
            if (!StringUtils.hasText(json)) {
                return null;
            }
            DrivingRoute route = JSON.parseObject(json, DrivingRoute.class);
            if (route != null) {
                route.syncPolylinePoints();
            }
            return route;
        } catch (Exception e) {
            log.warn("[轨迹纠偏] 读段缓存失败（按未命中处理）: key={}, err={}", key, e.getMessage());
            return null;
        }
    }

    private void writeCache(String key, List<List<Double>> points, boolean fallback) {
        if (redisTemplate == null || key == null || points == null || points.isEmpty()) {
            return;
        }
        try {
            DrivingRoute route = new DrivingRoute();
            route.setPolyline(pointsToString(points));
            route.syncPolylinePoints();
            route.setIsFallback(fallback);
            redisTemplate.opsForValue().set(key, JSON.toJSONString(route), SEGMENT_CACHE_TTL);
        } catch (Exception e) {
            log.warn("[轨迹纠偏] 写段缓存失败（不影响本次返回）: key={}, err={}", key, e.getMessage());
        }
    }

    private static String pointsToString(List<List<Double>> points) {
        StringBuilder builder = new StringBuilder();
        for (List<Double> point : points) {
            if (point == null || point.size() < 2) {
                continue;
            }
            if (builder.length() > 0) {
                builder.append(';');
            }
            builder.append(point.get(0)).append(',').append(point.get(1));
        }
        return builder.toString();
    }

    /** 直线降级点（BD09）：坐标非法时返回空列表，由前端按「无折线 + fallback」处理 */
    private static List<List<Double>> safeFallbackPoints(GpsPoint from, GpsPoint to) {
        try {
            return RouteCacheKey.fallbackPoints(
                    from.lng() + "," + from.lat(), to.lng() + "," + to.lat());
        } catch (IllegalArgumentException e) {
            log.warn("[轨迹纠偏] 直线降级构造失败（坐标非法）: {},{} -> {},{}", from.lng(), from.lat(), to.lng(), to.lat());
            return List.of();
        }
    }
}
