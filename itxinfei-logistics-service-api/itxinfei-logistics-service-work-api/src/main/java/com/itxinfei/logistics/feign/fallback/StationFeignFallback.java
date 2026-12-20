package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.DTO.HandoverConfirmDTO;
import com.itxinfei.logistics.DTO.ReceiptQueryDTO;
import com.itxinfei.logistics.DTO.ReceiptUploadDTO;
import com.itxinfei.logistics.DTO.StationCheckinDTO;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.StationFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 场站作业 Feign 熔断降级（FEAT-027/028）：一律返回失败，由 BFF 原样透传给前端。
 */
@Slf4j
@Component
public class StationFeignFallback implements StationFeign {

    @Override
    public Result checkin(StationCheckinDTO dto) {
        log.warn("远程调用 itxinfei-logistics-work 失败: station.checkin(planId={})",
                dto == null ? null : dto.getPlanId());
        return Result.error("服务降级，到场签到失败");
    }

    @Override
    public Result findCheckin(Long planId) {
        log.warn("远程调用 itxinfei-logistics-work 失败: station.findCheckin(planId={})", planId);
        return Result.error("服务降级，签到记录查询失败");
    }

    @Override
    public Result createHandover(Long planId) {
        log.warn("远程调用 itxinfei-logistics-work 失败: station.createHandover(planId={})", planId);
        return Result.error("服务降级，交接单创建失败");
    }

    @Override
    public Result confirmHandover(HandoverConfirmDTO dto) {
        log.warn("远程调用 itxinfei-logistics-work 失败: station.confirmHandover(id={})",
                dto == null ? null : dto.getHandoverId());
        return Result.error("服务降级，交接确认失败");
    }

    @Override
    public Result findHandover(Long planId) {
        log.warn("远程调用 itxinfei-logistics-work 失败: station.findHandover(planId={})", planId);
        return Result.error("服务降级，交接单查询失败");
    }

    @Override
    public Result handoverConfirmed(Long planId) {
        log.warn("远程调用 itxinfei-logistics-work 失败: station.handoverConfirmed(planId={})", planId);
        return Result.error("服务降级，交接状态查询失败");
    }

    @Override
    public Result uploadReceipt(ReceiptUploadDTO dto) {
        log.warn("远程调用 itxinfei-logistics-work 失败: station.uploadReceipt(taskId={})",
                dto == null ? null : dto.getTaskTransportId());
        return Result.error("服务降级，回单上传失败");
    }

    @Override
    public Result archiveReceipt(Long id, Long operatorId) {
        log.warn("远程调用 itxinfei-logistics-work 失败: station.archiveReceipt(id={})", id);
        return Result.error("服务降级，回单归档失败");
    }

    @Override
    public Result verifyReceipt(Long id, Long operatorId) {
        log.warn("远程调用 itxinfei-logistics-work 失败: station.verifyReceipt(id={})", id);
        return Result.error("服务降级，回单核销失败");
    }

    @Override
    public Result pageReceipt(ReceiptQueryDTO query, Integer page, Integer pageSize) {
        log.warn("远程调用 itxinfei-logistics-work 失败: station.pageReceipt(page={},pageSize={})", page, pageSize);
        return Result.error("服务降级，回单分页查询失败");
    }

    @Override
    public Result listReceiptByTask(Long taskTransportId) {
        log.warn("远程调用 itxinfei-logistics-work 失败: station.listReceiptByTask(taskId={})", taskTransportId);
        return Result.error("服务降级，回单列表查询失败");
    }
}
