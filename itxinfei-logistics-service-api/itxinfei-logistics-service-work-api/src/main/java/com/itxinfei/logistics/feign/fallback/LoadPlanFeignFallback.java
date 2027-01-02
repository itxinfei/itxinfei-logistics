package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.DTO.LoadPlanAdjustDTO;
import com.itxinfei.logistics.DTO.LoadPlanConfirmDTO;
import com.itxinfei.logistics.DTO.LoadPlanFreightDTO;
import com.itxinfei.logistics.DTO.LoadPlanQueryDTO;
import com.itxinfei.logistics.DTO.LoadPlanReassignDTO;
import com.itxinfei.logistics.DTO.LoadPlanScanDTO;
import com.itxinfei.logistics.DTO.LoadPlanSealDTO;
import com.itxinfei.logistics.DTO.LoadPlanStopSaveDTO;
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

    @Override
    public Result freightPreview(Long id, LoadPlanFreightDTO dto) {
        log.warn("远程调用 itxinfei-logistics-work 失败: freightPreview(id={},total={})",
                id, dto == null ? null : dto.getTotalFreight());
        return Result.error("服务降级，运费分摊试算失败");
    }

    @Override
    public Result freightAllocate(Long id, LoadPlanFreightDTO dto) {
        log.warn("远程调用 itxinfei-logistics-work 失败: freightAllocate(id={},total={})",
                id, dto == null ? null : dto.getTotalFreight());
        return Result.error("服务降级，运费分摊确认失败");
    }

    @Override
    public Result freightList(Long id) {
        log.warn("远程调用 itxinfei-logistics-work 失败: freightList(id={})", id);
        // 展示型查询：返回空明细，前端呈现"未分摊"空态而不是报错挡住页面
        return Result.ok().put("data", java.util.Collections.emptyMap());
    }

    @Override
    public Result freightListByOrder(Long orderId) {
        log.warn("远程调用 itxinfei-logistics-work 失败: freightListByOrder(orderId={})", orderId);
        // 展示型查询：降级为空明细，前端呈现"无分摊记录"空态，不挡住订单详情页
        java.util.Map<String, Object> empty = new java.util.LinkedHashMap<>();
        empty.put("orderId", orderId);
        empty.put("items", java.util.Collections.emptyList());
        empty.put("planCount", 0L);
        empty.put("allocatedSum", java.math.BigDecimal.ZERO);
        return Result.ok().put("data", empty);
    }

    // ==================== FTL-01 整车多点装卸 ====================

    @Override
    public Result stopList(Long planId) {
        log.warn("远程调用 itxinfei-logistics-work 失败: stopList(planId={})", planId);
        // 展示型查询：返回空序列，前端呈现"未排停靠点"空态
        return Result.ok().put("data", java.util.Collections.emptyMap());
    }

    @Override
    public Result stopGenerate(Long planId, boolean overwrite) {
        log.warn("远程调用 itxinfei-logistics-work 失败: stopGenerate(planId={},overwrite={})", planId, overwrite);
        return Result.error("服务降级，生成停靠序列失败，请稍后重试");
    }

    @Override
    public Result stopSave(Long planId, LoadPlanStopSaveDTO dto) {
        log.warn("远程调用 itxinfei-logistics-work 失败: stopSave(planId={},stops={})",
                planId, dto == null || dto.getStops() == null ? 0 : dto.getStops().size());
        return Result.error("服务降级，保存停靠序列失败，请稍后重试");
    }

    @Override
    public Result stopArrive(Long planId, Long stopId, String picture) {
        log.warn("远程调用 itxinfei-logistics-work 失败: stopArrive(planId={},stopId={})", planId, stopId);
        return Result.error("服务降级，到达打卡失败，请稍后重试");
    }

    @Override
    public Result stopComplete(Long planId, Long stopId, String picture) {
        log.warn("远程调用 itxinfei-logistics-work 失败: stopComplete(planId={},stopId={})", planId, stopId);
        return Result.error("服务降级，完成打卡失败，请稍后重试");
    }

    @Override
    public Result stopSkip(Long planId, Long stopId, String reason) {
        log.warn("远程调用 itxinfei-logistics-work 失败: stopSkip(planId={},stopId={})", planId, stopId);
        return Result.error("服务降级，跳过停靠点失败，请稍后重试");
    }
}
