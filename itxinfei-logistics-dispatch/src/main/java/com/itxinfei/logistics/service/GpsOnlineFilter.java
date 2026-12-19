package com.itxinfei.logistics.service;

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
 * 不阻断调度主流程。从 {@code TaskTripsSchedulingServiceImpl} 抽出，供候选装配与旧链路复用。</p>
 *
 * @author itxinfei
 */
@Slf4j
@Component
public class GpsOnlineFilter {

    @Autowired
    private NettyTraceFeign nettyTraceFeign;

    @Autowired
    private DynamicConfigService dynamicConfigService;

    /**
     * 判定在线车辆集合：数据源 = itxinfei-logistics-netty /trace/latestAll(type=1 车辆)。
     *
     * <p>无心跳记录的条目按在线处理（保守放行，仅剔除明确离线的）。</p>
     *
     * @param truckIds 待判定车辆ID集合（itxinfei-logistics-base String 边界）
     * @return 在线车辆ID子集；查询失败/为空时返回入参集合（降级不过滤）
     */
    public Set<String> onlineTruckIds(Set<String> truckIds) {
        if (truckIds == null || truckIds.isEmpty()) {
            return Collections.emptySet();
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
