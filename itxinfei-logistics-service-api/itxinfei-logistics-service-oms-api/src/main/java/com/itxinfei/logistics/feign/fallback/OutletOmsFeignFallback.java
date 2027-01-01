package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.DTO.OutletArrivalDTO;
import com.itxinfei.logistics.DTO.OutletExceptionCmd;
import com.itxinfei.logistics.DTO.OutletStatsDTO;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.OutletOmsFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 自提点 Feign 熔断降级（A-6，目标 oms）
 *
 * <p>读接口返回空结果，写接口返回失败 Result——绝不静默成功，避免 BFF 误判异常登记已生效。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-28
 */
@Slf4j
@Component
public class OutletOmsFeignFallback implements OutletOmsFeign {

    @Override
    public PageResponse<OutletArrivalDTO> customerArrivals(String memberId, List<Integer> statusList,
                                                            Integer page, Integer pageSize) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: customerArrivals(memberId={}), 返回空分页", memberId);
        return PageResponse.<OutletArrivalDTO>builder()
                .items(Collections.emptyList()).counts(0L).page(page).pagesize(pageSize).build();
    }

    @Override
    public PageResponse<OutletArrivalDTO> arrivals(Long orgId, List<Integer> statusList,
                                                   Integer page, Integer pageSize) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: arrivals(orgId={}, statusList={}), 返回空分页",
                orgId, statusList);
        return PageResponse.<OutletArrivalDTO>builder()
                .items(Collections.emptyList()).counts(0L).page(page).pagesize(pageSize).build();
    }

    @Override
    public OutletStatsDTO stats(Long orgId, String start, String end) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: stats(orgId={}, start={}, end={}), 返回空统计",
                orgId, start, end);
        return new OutletStatsDTO();
    }

    @Override
    public Result reject(String orderId, OutletExceptionCmd cmd) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: reject(orderId={}), 返回失败", orderId);
        return Result.error("自提点服务暂不可用，请稍后重试");
    }

    @Override
    public Result returnTrigger(String orderId, OutletExceptionCmd cmd) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: returnTrigger(orderId={}), 返回失败", orderId);
        return Result.error("自提点服务暂不可用，请稍后重试");
    }

    @Override
    public Result redirect(String orderId, OutletExceptionCmd cmd) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: redirect(orderId={}), 返回失败", orderId);
        return Result.error("自提点服务暂不可用，请稍后重试");
    }

    @Override
    public Result damage(String orderId, OutletExceptionCmd cmd) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: damage(orderId={}), 返回失败", orderId);
        return Result.error("自提点服务暂不可用，请稍后重试");
    }

    @Override
    public Result pickupLock(Long orgId, String orderId) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: pickupLock(orgId={}, orderId={}), 返回失败", orgId, orderId);
        return Result.error("自提点服务暂不可用，请稍后重试");
    }

    @Override
    public Result pickupUnlock(Long orgId, String orderId, Map<String, String> body) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: pickupUnlock(orgId={}, orderId={}), 返回失败", orgId, orderId);
        return Result.error("自提点服务暂不可用，请稍后重试");
    }
}
