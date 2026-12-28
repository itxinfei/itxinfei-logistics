package com.itxinfei.logistics.feign.truck.fallback;

import com.itxinfei.logistics.DTO.truck.TruckDto;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.feign.truck.TruckFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;

/**
 * 车辆Feign接口熔断降级
 */
@Slf4j
@Component
public class TruckFeignFallback implements TruckFeign {

    @Override
    public TruckDto saveTruck(TruckDto dto) {
        log.warn("远程调用 itxinfei-logistics-base 失败: saveTruck({}), 返回null", dto);
        return null;
    }

    @Override
    public TruckDto fineById(String id) {
        log.warn("远程调用 itxinfei-logistics-base 失败: fineById({}), 返回null", id);
        return null;
    }

    @Override
    public PageResponse<TruckDto> findByPage(Integer page, Integer pageSize, String truckTypeId, String licensePlate, String fleetId) {
        log.warn("远程调用 itxinfei-logistics-base 失败: findByPage(page={}, pageSize={}, truckTypeId={}, licensePlate={}, fleetId={}), 返回空分页", page, pageSize, truckTypeId, licensePlate, fleetId);
        PageResponse<TruckDto> result = new PageResponse<>();
        result.setCounts(0L);
        result.setPagesize(pageSize);
        result.setPages(0L);
        result.setPage(page);
        result.setItems(Collections.emptyList());
        return result;
    }

    @Override
    public List<TruckDto> findAll(List<String> ids, String fleetId) {
        log.warn("远程调用 itxinfei-logistics-base 失败: findAll(ids={}, fleetId={}), 返回空列表", ids, fleetId);
        return Collections.emptyList();
    }

    @Override
    public TruckDto update(String id, TruckDto dto) {
        log.warn("远程调用 itxinfei-logistics-base 失败: update({}), 返回null", id);
        return null;
    }

    @Override
    public Integer count(String fleetId) {
        log.warn("远程调用 itxinfei-logistics-base 失败: count(fleetId={}), 返回0", fleetId);
        return 0;
    }

    @Override
    public Result disable(String id) {
        log.warn("远程调用 itxinfei-logistics-base 失败: disable({}), 返回失败结果", id);
        return Result.error("服务降级，disable执行失败");
    }

    @Override
    public Result updateHeartbeat(String deviceGpsId, LocalDateTime heartbeatTime) {
        log.warn("远程调用 itxinfei-logistics-base 失败: updateHeartbeat(deviceGpsId={}, heartbeatTime={}), 返回失败结果", deviceGpsId, heartbeatTime);
        return Result.error("服务降级，updateHeartbeat执行失败");
    }

    @Override
    public Result markOffline(LocalDateTime threshold) {
        log.warn("远程调用 itxinfei-logistics-base 失败: markOffline(threshold={}), 返回失败结果", threshold);
        return Result.error("服务降级，markOffline执行失败");
    }

    @Override
    public Result updateTaskStatus(Long id, Integer value) {
        // 降级不重试：任务态是"辅助标记"，丢一次可以让下一次任务流转自然纠正；
        // 但不能返回成功，否则 work 侧日志会误以为车况已同步。
        log.warn("远程调用 itxinfei-logistics-base 失败: updateTaskStatus(id={}, value={}), 返回失败结果", id, value);
        return Result.error("服务降级，updateTaskStatus执行失败");
    }

    @Override
    public Result updateFault(Long id, Integer value) {
        // 故障态直接决定派车门禁，宁可让调用方明确失败并提示重试，也不能返回成功
        log.warn("远程调用 itxinfei-logistics-base 失败: updateFault(id={}, value={}), 返回失败结果", id, value);
        return Result.error("服务降级，故障态更新失败，请重试");
    }
}
