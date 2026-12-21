package com.itxinfei.logistics.service.impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.itxinfei.logistics.DTO.OutletSummaryVO;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.OutletFeign;
import com.itxinfei.logistics.service.OutletAggregatorService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;

/**
 * 网点库存汇总聚合实现：调用 auth 内部端点，本层不做任何网点数据计算。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OutletAggregatorServiceImpl implements OutletAggregatorService {

    private final OutletFeign outletFeign;

    private final ObjectMapper objectMapper;

    @Override
    public List<OutletSummaryVO> summary() {
        Result result = outletFeign.summary();
        if (result == null || !Integer.valueOf(0).equals(result.get("code"))) {
            // 降级不抛异常：大屏保留框架，前端按错误态提示（区别于"真的没有网点"）
            log.error("[网点汇总] auth 返回异常：{}", result == null ? "无返回" : result.get("msg"));
            return Collections.emptyList();
        }
        Object data = result.get("data");
        if (data == null) {
            return Collections.emptyList();
        }
        try {
            // Feign 反序列化后 data 是 LinkedHashMap 列表，需按契约类型还原
            return objectMapper.convertValue(data, new TypeReference<List<OutletSummaryVO>>() {
            });
        } catch (IllegalArgumentException e) {
            log.error("[网点汇总] 出参解析失败", e);
            return Collections.emptyList();
        }
    }
}
