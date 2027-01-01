package com.itxinfei.logistics.common.gps;

import java.time.LocalDateTime;

/**
 * 停留点识别入参（《93》M7：在线实时触发与夜间回填共用的事实结构）。
 *
 * <p>为什么不让调用方直接构造实体：识别（"这段算不算停留"）与定性（"算什么停留"）是两件事。
 * 调用方只给出窗口事实（起止时间、中心坐标、故障数），定性与落库策略由
 * {@link StayTypeClassifier} + 各模块自己的持久化代码负责，换算法不用改调用方。</p>
 *
 * <p>放在 common 的原因：netty（在线）与 base（夜间 Job）都要用；事实结构与枚举、分类器同处一包，
 * 避免 base 反向依赖 netty。</p>
 *
 * @param truckId    车辆ID（字符串，与设备上报口径一致）
 * @param plate      车牌号（冗余展示，可空）
 * @param startTime  停留开始时间（窗口首点）
 * @param endTime    当前最新点时间（停留仍在持续时会随窗口滚动刷新）
 * @param centerLng  停留中心经度（WGS84）
 * @param centerLat  停留中心纬度（WGS84）
 * @param faultCount 停留区间内的一线车辆故障告警条数（VEHICLE_BREAKDOWN=13）
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
public record StayPointCandidate(String truckId, String plate,
                                LocalDateTime startTime, LocalDateTime endTime,
                                double centerLng, double centerLat,
                                int faultCount) {
}
