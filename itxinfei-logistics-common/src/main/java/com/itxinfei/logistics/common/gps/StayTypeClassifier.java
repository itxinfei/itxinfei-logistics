package com.itxinfei.logistics.common.gps;

import com.itxinfei.logistics.common.geo.GeoMath;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

/**
 * 停留类型推断（《93》§SPEC-3.6 五级决策树，纯函数、无副作用、可单测）。
 *
 * <p>优先级自上而下，先命中先取：</p>
 * <ol>
 *   <li>LOADING/UNLOADING：停留区间内有揽收/送达状态任务，且订单地址距停留中心 ≤500m
 *       （依赖 work 运输任务域，本批未接，{@link LoadContext} 传 null 即跳过）；</li>
 *   <li>FAULT：停留区间内有一线「车辆故障」告警（VEHICLE_BREAKDOWN=13）；</li>
 *   <li>REST / SHORT_REST：停留与夜间 22:00~06:00 有交集，按时长分档；</li>
 *   <li>POSSIBLE_LOAD：停留 ≥1h 且位于站点覆盖的县城乡镇（依赖 107 网点域，本批未接）；</li>
 *   <li>UNKNOWN：兜底，留给运营手动标注。</li>
 * </ol>
 *
 * <p><b>为什么把依赖外部域的判据设计成可空上下文</b>：M7 第一批只落「识别 + 持久化」，
 * 跨域（work 任务状态 / 107 网点）数据源尚未接入。上下文对象留出字段而不是删掉分支，
 * 后续批次只需在调用方填上下文，分类器本体不用再改。</p>
 *
 * <p><b>放 common 的原因</b>：在线识别（netty 消费者）与夜间回填（base Job）必须共用同一套口径，
 * 两处各写一份决策树迟早漂移（例如故障码从 13 改成别的值）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
public final class StayTypeClassifier {

    /** 装/卸货判定的地址半径（米，《93》§SPEC-3.6） */
    public static final double ORDER_ADDRESS_RADIUS_METERS = 500.0;

    /** REST 下限（秒）：2 小时 */
    public static final long REST_MIN_SECONDS = 2 * 60 * 60L;

    /** SHORT_REST 下限（秒）：1 小时 */
    public static final long SHORT_REST_MIN_SECONDS = 60 * 60L;

    /** POSSIBLE_LOAD 下限（秒）：1 小时 */
    public static final long POSSIBLE_LOAD_MIN_SECONDS = 60 * 60L;

    /** 夜间时段：22:00 ~ 次日 06:00 */
    public static final int NIGHT_START_HOUR = 22;
    public static final int NIGHT_END_HOUR = 6;

    /** 扫描夜间重叠的最大小时数（防异常时间跨度导致死循环） */
    private static final int MAX_SCAN_HOURS = 24 * 60;

    /**
     * 装卸货上下文（依赖 work 运输任务域）。
     *
     * @param taskStatus  任务状态语义名（PICKUP/DELIVERED 等，大小写不敏感）
     * @param orderLng    订单地址经度（WGS84）
     * @param orderLat    订单地址纬度（WGS84）
     */
    public record LoadContext(String taskStatus, double orderLng, double orderLat) {
    }

    /**
     * 站点上下文（依赖 107 网点域）。
     *
     * @param nearStation 停留中心是否落在县城乡镇站点覆盖范围内（≤500m）
     */
    public record StationContext(boolean nearStation) {
    }

    /**
     * 推断结果。
     *
     * @param type     停留类型
     * @param ruleCode 命中规则码（{@link StayTypeEnum#getRuleCode()}），落 inference_rule
     */
    public record Result(StayTypeEnum type, String ruleCode) {
    }

    private StayTypeClassifier() {
    }

    /**
     * 按决策树推断停留类型。
     *
     * @param candidate 停留事实（非空）
     * @param load      装卸货上下文，可为 null（未接跨域数据时跳过该级）
     * @param station   站点上下文，可为 null（同上）
     * @return 推断结果，永不为 null
     */
    public static Result classify(StayPointCandidate candidate, LoadContext load, StationContext station) {
        if (candidate == null) {
            return new Result(StayTypeEnum.UNKNOWN, StayTypeEnum.UNKNOWN.getRuleCode());
        }
        long durationSeconds = durationSeconds(candidate);
        boolean night = overlapsNight(candidate.startTime(), candidate.endTime());

        // 1. 装/卸货：任务状态 + 地址距离（跨域数据缺失时整级跳过）
        if (load != null && durationSeconds >= 0) {
            Result loadResult = judgeLoad(load, candidate);
            if (loadResult != null) {
                return loadResult;
            }
        }

        // 2. 故障停：一线上报的车辆故障告警落在停留区间内
        if (candidate.faultCount() > 0) {
            return new Result(StayTypeEnum.FAULT, StayTypeEnum.FAULT.getRuleCode());
        }

        // 3. 夜间休息：优先长休，其次短休
        if (night) {
            if (durationSeconds >= REST_MIN_SECONDS) {
                return new Result(StayTypeEnum.REST, StayTypeEnum.REST.getRuleCode());
            }
            if (durationSeconds >= SHORT_REST_MIN_SECONDS) {
                return new Result(StayTypeEnum.SHORT_REST, StayTypeEnum.SHORT_REST.getRuleCode());
            }
        }

        // 4. 疑似等装货：白天长停留 + 站点覆盖范围（跨域数据缺失时整级跳过）
        if (station != null && station.nearStation()
                && durationSeconds >= POSSIBLE_LOAD_MIN_SECONDS) {
            return new Result(StayTypeEnum.POSSIBLE_LOAD, StayTypeEnum.POSSIBLE_LOAD.getRuleCode());
        }

        // 5. 兜底：未知，不自动归类
        return new Result(StayTypeEnum.UNKNOWN, StayTypeEnum.UNKNOWN.getRuleCode());
    }

    /** 便捷重载：无跨域上下文（本批生产路径的默认形态） */
    public static Result classify(StayPointCandidate candidate) {
        return classify(candidate, null, null);
    }

    /**
     * 装/卸货判定：任务状态语义名 + 订单地址距离。
     *
     * @return 命中则返回结果，否则 null 让下一级继续
     */
    private static Result judgeLoad(LoadContext load, StayPointCandidate candidate) {
        String status = load.taskStatus() == null ? "" : load.taskStatus().trim().toUpperCase();
        if (status.isEmpty()) {
            return null;
        }
        double distance = GeoMath.haversineMeters(
                candidate.centerLng(), candidate.centerLat(), load.orderLng(), load.orderLat());
        if (distance > ORDER_ADDRESS_RADIUS_METERS) {
            return null;
        }
        if ("PICKUP".equals(status) || "揽收".equals(status)) {
            return new Result(StayTypeEnum.LOADING, StayTypeEnum.LOADING.getRuleCode());
        }
        if ("DELIVERED".equals(status) || "签收".equals(status) || "DELIVERY".equals(status)) {
            return new Result(StayTypeEnum.UNLOADING, StayTypeEnum.UNLOADING.getRuleCode());
        }
        return null;
    }

    /** 停留时长（秒）；时间非法或 end 早于 start 时返回 0 */
    public static long durationSeconds(StayPointCandidate candidate) {
        if (candidate == null || candidate.startTime() == null || candidate.endTime() == null) {
            return 0L;
        }
        long seconds = ChronoUnit.SECONDS.between(candidate.startTime(), candidate.endTime());
        return Math.max(0L, seconds);
    }

    /**
     * 停留区间是否与夜间 22:00~06:00 有交集。
     *
     * <p>逐小时扫描而非只看起止小时：22:30 开始、次日 07:00 结束的停留同样算跨夜，
     * 只看端点会把它误判成纯夜间（反之亦然）。</p>
     */
    public static boolean overlapsNight(LocalDateTime start, LocalDateTime end) {
        if (start == null || end == null) {
            return false;
        }
        LocalDateTime effectiveEnd = end.isBefore(start) ? start : end;
        LocalDateTime cursor = start.truncatedTo(ChronoUnit.HOURS);
        int scanned = 0;
        while (cursor.isBefore(effectiveEnd) && scanned++ < MAX_SCAN_HOURS) {
            int hour = cursor.getHour();
            if (hour >= NIGHT_START_HOUR || hour < NIGHT_END_HOUR) {
                return true;
            }
            cursor = cursor.plusHours(1);
        }
        // 起点本身所在的小时（end==start 的零长度停留走这里）
        int startHour = start.getHour();
        return startHour >= NIGHT_START_HOUR || startHour < NIGHT_END_HOUR;
    }
}
