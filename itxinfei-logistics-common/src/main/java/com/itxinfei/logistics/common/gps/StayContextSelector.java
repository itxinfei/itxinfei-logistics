package com.itxinfei.logistics.common.gps;

import com.itxinfei.logistics.common.geo.GeoMath;

import java.util.List;

/**
 * 装卸货上下文选择器（《93》§SPEC-3.6 第一级判定的取数口径，纯函数、无副作用）。
 *
 * <p><b>干什么</b>：同一辆车的一个停留窗口，work 侧可能同时给出多条装/卸候选（时间锚点落在窗口内的任务
 * 可能不止一个，例如一趟多点配送）。选择器只负责挑出**离停留中心最近**的那条，转成 classifier 的
 * {@link StayTypeClassifier.LoadContext}；classifier 内部仍会按 500m 半径自行判定，所以「选谁」与「够不够近」
 * 是两道独立口径，这里不重复卡半径。</p>
 *
 * <p><b>为什么不把半径判断也放进来</b>：分类器的 {@code ORDER_ADDRESS_RADIUS_METERS} 是唯一真源；
 * 若在选择器里再写一次阈值，日后调半径会出现两处口径漂移。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
public final class StayContextSelector {

    private StayContextSelector() {
    }

    /**
     * 从候选中选出距停留中心最近的一条。
     *
     * @param candidates 候选（可为 null / 空）
     * @param centerLng  停留中心经度（WGS84）
     * @param centerLat  停留中心纬度（WGS84）
     * @return 最近候选；无候选 / 全部缺坐标 / 中心坐标非法时返回 null
     */
    public static StayLoadCandidate selectCandidate(List<StayLoadCandidate> candidates,
                                                    double centerLng, double centerLat) {
        if (candidates == null || candidates.isEmpty()
                || !Double.isFinite(centerLng) || !Double.isFinite(centerLat)) {
            return null;
        }
        StayLoadCandidate best = null;
        double bestDistance = Double.MAX_VALUE;
        for (StayLoadCandidate candidate : candidates) {
            if (candidate == null || !candidate.hasCoordinate()) {
                continue;
            }
            double distance = GeoMath.haversineMeters(centerLng, centerLat, candidate.lng(), candidate.lat());
            if (distance < bestDistance) {
                bestDistance = distance;
                best = candidate;
            }
        }
        return best;
    }

    /**
     * 最近候选的订单号（与 {@link #select} 选同一条，口径不漂移）。
     *
     * <p>用途：写入侧回填 {@code iot_track_stay_point.related_order_id}（该列存订单号字符串）。
     * 「最近」是空间口径，与分类器后续的 500m 判定互不干涉——这里只回答
     * 「这条停留大概率属于哪张单」，宁可留 null 也不猜。</p>
     *
     * @return 订单号；无候选 / 候选未解析出订单 返回 null
     */
    public static String selectOrderNo(List<StayLoadCandidate> candidates,
                                       double centerLng, double centerLat) {
        StayLoadCandidate best = selectCandidate(candidates, centerLng, centerLat);
        return best == null ? null : best.orderNo();
    }

    /**
     * 从候选中选出距停留中心最近的一条，转成 classifier 的上下文。
     *
     * @param candidates 候选（可为 null / 空）
     * @param centerLng  停留中心经度（WGS84）
     * @param centerLat  停留中心纬度（WGS84）
     * @return 最近候选对应的 LoadContext；无候选 / 全部缺坐标 / 中心坐标非法时返回 null
     *         （调用方传 null 给 classifier 即跳过 LOADING/UNLOADING 分支）
     */
    public static StayTypeClassifier.LoadContext select(List<StayLoadCandidate> candidates,
                                                        double centerLng, double centerLat) {
        StayLoadCandidate best = selectCandidate(candidates, centerLng, centerLat);
        if (best == null) {
            return null;
        }
        return new StayTypeClassifier.LoadContext(best.phase(), best.lng(), best.lat());
    }
}
