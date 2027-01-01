package com.itxinfei.logistics.config;

import com.itxinfei.logistics.common.config.dynamic.DynamicConfigService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * GPS 告警阈值运行期读取（P1：阈值入库，后台可改，免重启）。
 *
 * <p>读取优先级（沿用 CFG-01 口径）：同库 {@code sys_config}（{@code tenant_id=0} 且 {@code status=1}）
 * → Spring {@link org.springframework.core.env.Environment}（application.yml / 环境变量 / {@code -D}）
 * → 本类默认值。</p>
 *
 * <p>{@link DynamicConfigService} 内含 TTL 缓存（{@code xinfei.config.cache-ttl-seconds}，默认 30 秒），
 * 管理端「参数配置」修改后最长 30 秒在全链路生效，无需重启服务；库不可用时自动回落 yml，不阻断业务。</p>
 */
@Component
@RequiredArgsConstructor
public class GpsAlertSettings {

    /** 告警总开关 */
    public static final String KEY_ENABLED = "gps.alert.enabled";
    /** Webhook 通知地址 */
    public static final String KEY_WEBHOOK_URL = "gps.alert.webhook-url";
    /** 超速阈值（km/h） */
    public static final String KEY_SPEED_LIMIT_KMH = "gps.alert.speed-limit-kmh";
    /** 长时间停留判定阈值（分钟） */
    public static final String KEY_STAY_THRESHOLD_MINUTES = "gps.alert.stay-threshold-minutes";
    /** 停留检测窗口（最近轨迹点个数） */
    public static final String KEY_STAY_CHECK_WINDOW = "gps.alert.stay-check-window";
    /** 停留位置漂移容差（度） */
    public static final String KEY_STAY_POSITION_THRESHOLD = "gps.alert.stay-position-threshold";
    /** 偏航距离阈值（km） */
    public static final String KEY_DEVIATE_THRESHOLD_KM = "gps.alert.deviate-threshold-km";
    /** 心跳超时判定（分钟） */
    public static final String KEY_HEARTBEAT_TIMEOUT_MINUTES = "gps.alert.heartbeat-timeout-minutes";
    /** 无业务主体告警时间窗去重（分钟） */
    public static final String KEY_GLOBAL_DEDUPE_WINDOW_MINUTES = "gps.alert.global-dedupe-window-minutes";
    /** 轨迹数据保留天数（<=0 表示不清理） */
    public static final String KEY_TRACE_RETENTION_DAYS = "gps.trace.retention-days";
    /** 连续几次超出到场半径才判偏航（《79》卡 H-3） */
    public static final String KEY_FENCE_DEVIATE_TIMES = "gps.alert.fence-deviate-times";
    /** 到场自动打卡半径（米，《79》卡 H-3） */
    public static final String KEY_ARRIVE_RADIUS_METERS = "gps.alert.arrive-radius-meters";
    /** 快递员偏离计划走廊阈值（米，《109》§SPEC-3） */
    public static final String KEY_COURIER_DEVIATE_THRESHOLD_METERS = "gps.alert.courier-deviate-threshold-meters";
    /** 连续几个轨迹点超阈值才判偏离（《109》§SPEC-3） */
    public static final String KEY_COURIER_DEVIATE_TIMES = "gps.alert.courier-deviate-times";
    /** 末端路线重排总开关（关掉后不再发 COURIER_ROUTE_DEVIATE 事件） */
    public static final String KEY_COURIER_ROUTE_RECALC_ENABLED = "gps.alert.courier-route-recalc-enabled";

    // ===== 《93》M7 轨迹停留点（2027-01-01 新增） =====

    /** 停留点持久化总开关（关掉后停留命中仍只发 STAY_TOO_LONG 告警，不落 iot_track_stay_point） */
    public static final String KEY_TRACK_STAY_ENABLED = "gps.track.stay.enabled";
    /** 停留持续期间刷新 DB 的最小间隔（秒）：命中即插入，之后同一停留按此间隔滚动更新 end_time/时长 */
    public static final String KEY_TRACK_STAY_UPDATE_INTERVAL_SECONDS = "gps.track.stay.update-interval-seconds";
    /** 停留去重标记的 Redis TTL（分钟）：超过该时长没有新停留，标记自然过期，不残留 */
    public static final String KEY_TRACK_STAY_CACHE_TTL_MINUTES = "gps.track.stay.cache-ttl-minutes";
    /** 段间路线批量上限（调 M1 批量端点的单批对数，须与 web-manager BATCH_LIMIT 对齐） */
    public static final String KEY_TRACK_ROUTE_BATCH_LIMIT = "gps.track.route.batch-limit";

    private final DynamicConfigService config;

    public boolean enabled() {
        return config.getBoolean(KEY_ENABLED, true);
    }

    public String webhookUrl() {
        return config.get(KEY_WEBHOOK_URL, "");
    }

    public double speedLimitKmh() {
        return config.getDouble(KEY_SPEED_LIMIT_KMH, 120d);
    }

    public long stayThresholdMinutes() {
        return config.getLong(KEY_STAY_THRESHOLD_MINUTES, 30L);
    }

    public int stayCheckWindow() {
        return config.getInt(KEY_STAY_CHECK_WINDOW, 10);
    }

    public double stayPositionThreshold() {
        return config.getDouble(KEY_STAY_POSITION_THRESHOLD, 0.001d);
    }

    public double deviateThresholdKm() {
        return config.getDouble(KEY_DEVIATE_THRESHOLD_KM, 2.0d);
    }

    public long heartbeatTimeoutMinutes() {
        return config.getLong(KEY_HEARTBEAT_TIMEOUT_MINUTES, 5L);
    }

    public long globalDedupeWindowMinutes() {
        return config.getLong(KEY_GLOBAL_DEDUPE_WINDOW_MINUTES, 10L);
    }

    public int traceRetentionDays() {
        return config.getInt(KEY_TRACE_RETENTION_DAYS, 30);
    }

    /**
     * 连续超出到场半径的判定次数（默认 3）：单点越界多半是 GPS 漂移，
     * 连续 N 个点都在圈外才判"偏航"，避免隧道口、高架下层误报。
     */
    public int fenceDeviateTimes() {
        int times = config.getInt(KEY_FENCE_DEVIATE_TIMES, 3);
        return times < 1 ? 1 : times;
    }

    /**
     * 到场自动打卡半径（米，默认 500）。卡集指定 500m；改大更容易误打卡，改小会漏打。
     */
    public double arriveRadiusMeters() {
        double meters = config.getDouble(KEY_ARRIVE_RADIUS_METERS, 500d);
        return meters <= 0 ? 500d : meters;
    }

    /**
     * 快递员偏离计划走廊阈值（米，默认 500，《109》§SPEC-3）。
     *
     * <p>为什么不用干线那种 2km：末端停靠点间距本身只有几百米到几公里，
     * 阈值过大等于永远不触发；500m 与《79》卡 H-3 的到场半径同值，口径统一。</p>
     */
    public double courierDeviateThresholdMeters() {
        double meters = config.getDouble(KEY_COURIER_DEVIATE_THRESHOLD_METERS, 500d);
        return meters <= 0 ? 500d : meters;
    }

    /** 连续超阈值的轨迹点个数（默认 3），与 {@link #fenceDeviateTimes()} 同语义 */
    public int courierDeviateTimes() {
        int times = config.getInt(KEY_COURIER_DEVIATE_TIMES, 3);
        return times < 1 ? 1 : times;
    }

    /** 末端路线重排总开关（默认开）：排查期可经 sys_config 临时关掉事件发布 */
    public boolean courierRouteRecalcEnabled() {
        return config.getBoolean(KEY_COURIER_ROUTE_RECALC_ENABLED, true);
    }

    // ===== 《93》M7 轨迹停留点 =====

    /**
     * 停留点持久化开关，默认开。
     *
     * <p>为什么可关：停留落库是增强项，写库抖动/字段口径调整期可整体降级回「只告警不落库」，
     * 不必改代码或停消费线程。</p>
     */
    public boolean trackStayEnabled() {
        return config.getBoolean(KEY_TRACK_STAY_ENABLED, true);
    }

    /**
     * 同一停留刷新 DB 的最小间隔（秒，默认 300）。
     *
     * <p>命中即插入后，停留还没结束，之后每个轨迹点都算"同一停留"。若每点都 UPDATE，
     * 一个 2 小时停留就是 720 次写；按 5 分钟合并后约 24 次，时长精度对运营统计无影响。</p>
     */
    public long trackStayUpdateIntervalSeconds() {
        long seconds = config.getLong(KEY_TRACK_STAY_UPDATE_INTERVAL_SECONDS, 300L);
        return seconds < 1 ? 1 : seconds;
    }

    /** 停留去重标记 TTL（分钟，默认 120），须大于一次合理停留的时长 */
    public long trackStayCacheTtlMinutes() {
        long minutes = config.getLong(KEY_TRACK_STAY_CACHE_TTL_MINUTES, 120L);
        return minutes < 1 ? 1 : minutes;
    }

    /** 段间路线单批对数上限（默认 10，与 web-manager {@code GeoController.BATCH_LIMIT} 对齐） */
    public int trackRouteBatchLimit() {
        int limit = config.getInt(KEY_TRACK_ROUTE_BATCH_LIMIT, 10);
        return limit < 1 ? 10 : limit;
    }
}