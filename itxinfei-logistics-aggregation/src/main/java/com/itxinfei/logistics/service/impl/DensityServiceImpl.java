package com.itxinfei.logistics.service.impl;

import com.itxinfei.logistics.DTO.DensityDrilldownDTO;
import com.itxinfei.logistics.DTO.DensityDrilldownQueryDTO;
import com.itxinfei.logistics.DTO.DensityQueryDTO;
import com.itxinfei.logistics.DTO.HeatPointDTO;
import com.itxinfei.logistics.mapper.DensityMapper;
import com.itxinfei.logistics.service.DensityService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 热力图聚合实现（《92》§SPEC-3 / §4.2）。
 *
 * <p>缓存：{@code @Cacheable} TTL 60s，key = {@link DensityQueryDTO#cacheKey()}；
 * 只有未命中才会执行到本方法体，因此入口的 miss 日志就是「第二次请求命中缓存」的反证埋点。</p>
 *
 * <p>STOP 维度：M7 的 iot_track_stay_point 表在库中不存在，一律返回空列表，禁止用归档轨迹伪造停留点。</p>
 */
@Slf4j
@Service
public class DensityServiceImpl implements DensityService {

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** 缺省时间窗：近 7 天 */
    private static final int DEFAULT_RANGE_DAYS = 7;

    @Autowired
    private DensityMapper densityMapper;

    @Override
    @Cacheable(cacheNames = "density", key = "#query.cacheKey()")
    public List<HeatPointDTO> heatmap(DensityQueryDTO query) {
        String endTime = now();
        String startTime = minusDays(endTime, DEFAULT_RANGE_DAYS);
        query.normalize(startTime, endTime);
        log.info("DENSITY_CACHE_MISS heatmap key={} type={} gridSize={}",
                query.cacheKey(), query.getType(), query.getGridSize());

        List<HeatPointDTO> points;
        switch (query.getType()) {
            case DensityQueryDTO.TYPE_TRUCK:
                points = densityMapper.heatmapTruck(query);
                break;
            case DensityQueryDTO.TYPE_ORDER:
                points = densityMapper.heatmapOrder(query);
                break;
            case DensityQueryDTO.TYPE_ALARM:
                points = densityMapper.heatmapAlarm(query);
                break;
            case DensityQueryDTO.TYPE_TERMINAL:
                points = terminalPoints(densityMapper.heatmapTerminal(query));
                break;
            case DensityQueryDTO.TYPE_STOP:
                // M7 未落地：无 iot_track_stay_point，返回空数组而不是假数据
                points = Collections.emptyList();
                break;
            default:
                throw new IllegalArgumentException("不支持的热力图维度：" + query.getType());
        }
        return points == null ? new ArrayList<>() : points;
    }

    @Override
    @Cacheable(cacheNames = "densityDrill", key = "#query.cacheKey()")
    public List<DensityDrilldownDTO> drilldown(DensityDrilldownQueryDTO query) {
        query.normalize();
        log.info("DENSITY_CACHE_MISS drilldown key={} type={}", query.cacheKey(), query.getType());

        List<DensityDrilldownDTO> rows;
        switch (query.getType()) {
            case DensityDrilldownQueryDTO.TYPE_TRUCK:
                rows = densityMapper.drilldownTruck(query);
                break;
            case DensityDrilldownQueryDTO.TYPE_ORDER:
                rows = densityMapper.drilldownOrder(query);
                break;
            case DensityDrilldownQueryDTO.TYPE_ALARM:
                rows = densityMapper.drilldownAlarm(query);
                break;
            case DensityDrilldownQueryDTO.TYPE_TERMINAL:
                rows = densityMapper.drilldownTerminal(query);
                break;
            default:
                throw new IllegalArgumentException("不支持的下钻维度：" + query.getType());
        }
        return rows == null ? new ArrayList<>() : rows;
    }

    /**
     * TERMINAL 的 count 统一取派件量（前端 visualMap 以 count 着色），并保留爆仓率等末端字段。
     */
    private List<HeatPointDTO> terminalPoints(List<HeatPointDTO> points) {
        for (HeatPointDTO p : points) {
            long total = p.getTotalPieces() == null ? 0L : p.getTotalPieces();
            p.setCount(total);
            if (p.getName() == null) {
                p.setName("");
            }
        }
        return points;
    }

    private static String now() {
        return LocalDateTime.now().format(TIME_FORMAT);
    }

    private static String minusDays(String endTime, int days) {
        LocalDateTime end = LocalDateTime.parse(endTime, TIME_FORMAT);
        return end.minusDays(days).format(TIME_FORMAT);
    }
}
