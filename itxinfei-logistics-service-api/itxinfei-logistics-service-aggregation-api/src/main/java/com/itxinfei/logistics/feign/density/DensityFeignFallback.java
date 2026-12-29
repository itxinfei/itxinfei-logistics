package com.itxinfei.logistics.feign.density;

import com.itxinfei.logistics.DTO.DensityDrilldownDTO;
import com.itxinfei.logistics.DTO.HeatPointDTO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;

/**
 * 热力图聚合 Feign 熔断降级（《92》§SPEC-4.1）。
 *
 * <p>返回空列表而非抛异常：大屏保留框架不白屏；「真的没有数据」与「服务降级」的区分由页面错误态承担，
 * 不在降级里伪造热力点。</p>
 */
@Component
public class DensityFeignFallback implements DensityFeign {

    private static final Logger log = LoggerFactory.getLogger(DensityFeignFallback.class);

    @Override
    public List<HeatPointDTO> heatmap(String type, String startTime, String endTime, String gridSize,
                                      String swLat, String swLng, String neLat, String neLng) {
        log.error("远程调用 itxinfei-logistics-aggregation 失败: density/heatmap type={}——本次热力图降级为空", type);
        return Collections.emptyList();
    }

    @Override
    public List<DensityDrilldownDTO> drilldown(String type, String swLat, String swLng, String neLat, String neLng,
                                               Integer limit, String startTime, String endTime) {
        log.error("远程调用 itxinfei-logistics-aggregation 失败: density/drilldown type={}——本次下钻降级为空", type);
        return Collections.emptyList();
    }
}
