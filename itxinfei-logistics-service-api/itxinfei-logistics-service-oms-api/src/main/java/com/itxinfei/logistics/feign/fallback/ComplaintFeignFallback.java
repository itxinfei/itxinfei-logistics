package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.DTO.ComplaintCompensateDTO;
import com.itxinfei.logistics.DTO.ComplaintCreateDTO;
import com.itxinfei.logistics.DTO.ComplaintProcessDTO;
import com.itxinfei.logistics.DTO.ComplaintRejectDTO;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.ComplaintFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 客服工单（C19）Feign 熔断降级
 */
@Slf4j
@Component
public class ComplaintFeignFallback implements ComplaintFeign {

    @Override
    public Result create(ComplaintCreateDTO dto) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: complaint.create(orderId={})",
                dto == null ? null : dto.getOrderId());
        return Result.error("服务降级，工单发起失败");
    }

    @Override
    public Result page(Integer page, Integer pageSize, Long orderId, Integer status, Integer source,
                       String type, String responsibleParty, Boolean overdue, String createBy,
                       String complaintScene, Integer escalationLevel) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: complaint.page(orderId={})", orderId);
        return Result.error("服务降级，工单分页查询失败");
    }

    @Override
    public Result detail(Long id) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: complaint.detail(id={})", id);
        return Result.error("服务降级，工单详情获取失败");
    }

    @Override
    public Result accept(Long id) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: complaint.accept(id={})", id);
        return Result.error("服务降级，工单受理失败");
    }

    @Override
    public Result fault(Long id, ComplaintProcessDTO dto) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: complaint.fault(id={})", id);
        return Result.error("服务降级，工单定责失败");
    }

    @Override
    public Result process(Long id, ComplaintProcessDTO dto) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: complaint.process(id={})", id);
        return Result.error("服务降级，工单处理失败");
    }

    @Override
    public Result compensate(Long id, ComplaintCompensateDTO dto) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: complaint.compensate(id={})", id);
        return Result.error("服务降级，工单赔付登记失败");
    }

    @Override
    public Result close(Long id) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: complaint.close(id={})", id);
        return Result.error("服务降级，工单关闭失败");
    }

    @Override
    public Result reject(Long id, ComplaintRejectDTO dto) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: complaint.reject(id={})", id);
        return Result.error("服务降级，工单驳回失败");
    }

    @Override
    public Result cancel(Long id) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: complaint.cancel(id={})", id);
        return Result.error("服务降级，工单取消失败");
    }

    @Override
    public Result toClaim(Long id) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: complaint.toClaim(id={})", id);
        return Result.error("服务降级，工单转理赔失败");
    }

    @Override
    public Result countByDriver(String month) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: complaint.countByDriver(month={})", month);
        return Result.error("服务降级，工单投诉数获取失败");
    }

    @Override
    public Result stats(String fromMonth, String toMonth) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: complaint.stats(from={}, to={})", fromMonth, toMonth);
        return Result.error("服务降级，工单统计报表获取失败");
    }
}
