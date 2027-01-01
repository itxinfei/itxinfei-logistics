package com.itxinfei.logistics.common.gps;

import com.itxinfei.logistics.common.config.dynamic.DynamicConfigService;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.NettyTraceFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 车辆 GPS 在线过滤器（FR-36 / C8《77》§5.2 硬约束 4）
 *
 * <p>车辆最近 GPS 心跳距现在 ≤ gps.offline.timeout.minutes 视为在线；查询异常时降级为全放行，
 * 不阻断调度主流程。从 {@code TaskTripsSchedulingServiceImpl} 抽出，供候选装配、旧链路、
 * work 侧人工确认闸口（Q-X43）共用。</p>
 *
 * <p>2026-12-26（Q-X43）：由 dispatch 上移至 common，避免同一「GPS 在线」口径在两个模块各写一份。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
@Slf4j
@Component
public class GpsOnlineFilter {

    /**
     * 可选注入：本组件位于 common，凡依赖 common 的服务都会被组件扫描到；
     * 未启用 Feign 扫描的服务（如 base / user / netty）没有 NettyTraceFeign bean，
     * 强制注入会让这些服务启动即失败。缺失时按「查询失败」降级放行，口径与下方 catch 一致。
     */
    @Autowired(required = false)
    private NettyTraceFeign nettyTraceFeign;

    @Autowired
    private DynamicConfigService dynamicConfigService;

    /**
     * 判定在线车辆集合：数据源 = itxinfei-logistics-netty /trace/latestAll(type=1 车辆)。
     *
     * <p><b>口径与实现一致，注意和直觉相反</b>：只有「出现在返回数据里、且心跳新鲜」
     * （或 reportTime 缺失/解析失败）的车辆才进本集合；<b>完全不在返回数据中的车辆按离线处理</b>，
     * 不会进集合 —— 下游 {@code LoadCapacityCalculator#checkVehicleEligibility} 会把
     * onlineStatus 非 1 的候选判成 OFFLINE_TRUCK 直接剔除。仅当整个查询失败/返回空时才降级返回入参全集。</p>
     *
     * <p>R-dispatch-0013：原注释写「无心跳记录的条目按在线处理」只覆盖了「在返回里但无 reportTime」
     * 这一种情况，与实现对「不在返回里」的处理不符，已订正。<b>「无 GPS 记录的新车」口径已拍板</b>
     * （2026-12-24）：视同离线、不可配载，维持现状不改行为；若日后要放行需重新拍板。</p>
     *
     * @param truckIds 待判定车辆ID集合（itxinfei-logistics-base String 边界）
     * @return 在线车辆ID子集；查询失败/为空时返回入参集合（降级不过滤）
     */
    public Set<String> onlineTruckIds(Set<String> truckIds) {
        if (truckIds == null || truckIds.isEmpty()) {
            return Collections.emptySet();
        }
        if (nettyTraceFeign == null) {
            log.warn("[FR-36] NettyTraceFeign 未装配（本服务无 Feign 扫描），降级为不过滤");
            return truckIds;
        }
        try {
            Result r = nettyTraceFeign.latestAll("1");
            if (r == null || r.get("data") == null) {
                log.warn("[FR-36] 车辆最新位置查询为空，降级为不过滤");
                return truckIds;
            }
            int offlineMinutes = dynamicConfigService.getInt("gps.offline.timeout.minutes", 30);
            LocalDateTime deadline = LocalDateTime.now().minusMinutes(offlineMinutes);
            Set<String> online = new HashSet<>();
            for (Object rowObj : (List<?>) r.get("data")) {
                if (!(rowObj instanceof Map)) {
                    continue;
                }
                Map<?, ?> row = (Map<?, ?>) rowObj;
                String businessId = String.valueOf(row.get("businessId"));
                if (!truckIds.contains(businessId)) {
                    continue;
                }
                Object rt = row.get("reportTime");
                if (rt == null) {
                    online.add(businessId);
                    continue;
                }
                try {
                    String s = String.valueOf(rt).replace(" ", "T");
                    if (s.length() > 29) {
                        s = s.substring(0, 29);
                    }
                    LocalDateTime last = LocalDateTime.parse(s);
                    if (last.isAfter(deadline)) {
                        online.add(businessId);
                    }
                } catch (Exception pe) {
                    log.debug("[FR-36] 心跳时间解析失败按在线处理: businessId={}, reportTime={}", businessId, rt);
                    online.add(businessId);
                }
            }
            return online;
        } catch (Exception e) {
            log.warn("[FR-36] 车辆在线状态查询异常，降级为不过滤（不阻断调度）: {}", e.getMessage());
            return truckIds;
        }
    }
}
