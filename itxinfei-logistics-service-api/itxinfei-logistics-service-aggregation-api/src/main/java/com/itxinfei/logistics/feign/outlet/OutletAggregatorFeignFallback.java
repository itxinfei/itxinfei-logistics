package com.itxinfei.logistics.feign.outlet;

import com.itxinfei.logistics.DTO.OutletSummaryVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;

/**
 * 网点库存汇总聚合 Feign 熔断降级。
 *
 * <p>返回空列表而非抛异常：大屏/汇总页保留框架不白屏；「真的没有网点」与「服务降级」
 * 的区分由页面错误态提示承担，不在降级里伪造数据。</p>
 */
@Component
public class OutletAggregatorFeignFallback implements OutletAggregatorFeign {

    private static final Logger log = LoggerFactory.getLogger(OutletAggregatorFeignFallback.class);

    @Override
    public List<OutletSummaryVO> summary() {
        log.error("远程调用 itxinfei-logistics-aggregation 失败: outlet/summary——本次汇总降级为空");
        return Collections.emptyList();
    }
}
