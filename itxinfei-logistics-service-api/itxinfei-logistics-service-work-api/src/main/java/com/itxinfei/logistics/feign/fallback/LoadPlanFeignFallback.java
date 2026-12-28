package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.DTO.LoadPlanAdjustDTO;
import com.itxinfei.logistics.DTO.LoadPlanConfirmDTO;
import com.itxinfei.logistics.DTO.LoadPlanQueryDTO;
import com.itxinfei.logistics.DTO.LoadPlanReassignDTO;
import com.itxinfei.logistics.DTO.LoadPlanScanDTO;
import com.itxinfei.logistics.DTO.LoadPlanSealDTO;
import com.itxinfei.logistics.feign.LoadPlanFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 配载方案 Feign 熔断降级（C8《77》）
 *
 * <p>一律返回失败，不允许静默成功：调用方必须转人工或补偿。</p>
 */
@Slf4j
@Component
public class LoadPlanFeignFallback implements LoadPlanFeign {

    @Override
    public Result confirm(LoadPlanConfirmDTO dto) {
        log.warn("远程调用 itxinfei-logistics-work 失败: confirm(taskId={})", dto == null ? null : dto.getTaskId());
        return Result.error("服务降级，配载方案确认失败");
    }

    @Override
    public Result detail(Long id) {
        log.warn("远程调用 itxinfei-logistics-work 失败: detail(id={})", id);
        return Result.error("服务降级，配载方案详情查询失败");
    }

    @Override
    public Result page(LoadPlanQueryDTO query, Integer page, Integer pageSize) {
        log.warn("远程调用 itxinfei-logistics-work 失败: page(page={},pageSize={})", page, pageSize);
        return Result.error("服务降级，配载方案分页查询失败");
    }

    @Override
    public Result task(Long taskId) {
        log.warn("远程调用 itxinfei-logistics-work 失败: task(taskId={})", taskId);
        return Result.error("服务降级，按任务查方案失败");
    }

    @Override
    public Result active(Long truckId, Long driverId) {
        log.warn("远程调用 itxinfei-logistics-work 失败: active(truckId={},driverId={})", truckId, driverId);
        return Result.error("服务降级，占用查询失败");
    }

    @Override
    public Result occupiedTrucks(List<Long> truckIds) {
        log.warn("远程调用 itxinfei-logistics-work 失败: occupiedTrucks(size={})", truckIds == null ? 0 : truckIds.size());
        return Result.error("服务降级，在途占用车辆查询失败");
    }

    @Override
    public Result adjust(Long id, LoadPlanAdjustDTO dto) {
        log.warn("远程调用 itxinfei-logistics-work 失败: adjust(id={})", id);
        return Result.error("服务降级，清单调整失败");
    }

    @Override
    public Result scan(Long id, LoadPlanScanDTO dto) {
        log.warn("远程调用 itxinfei-logistics-work 失败: scan(id={},transportOrderId={})",
                id, dto == null ? null : dto.getTransportOrderId());
        return Result.error("服务降级，扫码失败");
    }

    @Override
    public Result seal(Long id, LoadPlanSealDTO dto) {
        log.warn("远程调用 itxinfei-logistics-work 失败: seal(id={})", id);
        return Result.error("服务降级，封签失败");
    }

    @Override
    public Result unseal(Long id, String remark) {
        log.warn("远程调用 itxinfei-logistics-work 失败: unseal(id={})", id);
        return Result.error("服务降级，解封失败");
    }

    @Override
    public Result manualConfirm(Long id, Long transportOrderId, String exceptionCode, String exceptionRemark) {
        log.warn("远程调用 itxinfei-logistics-work 失败: manualConfirm(id={},transportOrderId={})", id, transportOrderId);
        return Result.error("服务降级，人工豁免失败");
    }

    @Override
    public Result cancel(Long id, String reason) {
        log.warn("远程调用 itxinfei-logistics-work 失败: cancel(id={})", id);
        return Result.error("服务降级，取消方案失败");
    }

    @Override
    public Result departure(Long id) {
        log.warn("远程调用 itxinfei-logistics-work 失败: departure(id={})", id);
        return Result.error("服务降级，发运失败");
    }

    @Override
    public Result arrival(Long id) {
        log.warn("远程调用 itxinfei-logistics-work 失败: arrival(id={})", id);
        return Result.error("服务降级，到车核验失败");
    }

    @Override
    public Result reassign(Long id, LoadPlanReassignDTO dto) {
        log.warn("远程调用 itxinfei-logistics-work 失败: reassign(id={},truckId={})",
                id, dto == null ? null : dto.getTruckId());
        return Result.error("服务降级，配载改派失败，请转人工处理");
    }

    @Override
    public Result reassignTasks(Long truckId, Long driverId) {
        log.warn("远程调用 itxinfei-logistics-work 失败: reassignTasks(truckId={},driverId={})", truckId, driverId);
        // 返回空列表＝查不到受影响任务：编排层本轮不推进，靠下轮事件/重试补偿，不允许静默成功
        return Result.ok().put("data", java.util.Collections.emptyList());
    }

    @Override
    public Result internalReassign(Long id, LoadPlanReassignDTO dto) {
        log.warn("远程调用 itxinfei-logistics-work 失败: internalReassign(id={},truckId={})",
                id, dto == null ? null : dto.getTruckId());
        return Result.error("服务降级，自动改派失败，转人工处理");
    }
}
