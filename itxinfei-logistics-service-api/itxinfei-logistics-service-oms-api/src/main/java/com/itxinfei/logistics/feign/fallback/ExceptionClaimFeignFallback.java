package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.DTO.ExceptionClaimCompensateDTO;
import com.itxinfei.logistics.DTO.ExceptionClaimConfirmDTO;
import com.itxinfei.logistics.DTO.ExceptionClaimRegisterDTO;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.ExceptionClaimFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 异常理赔（EXC-01）Feign 熔断降级
 */
@Slf4j
@Component
public class ExceptionClaimFeignFallback implements ExceptionClaimFeign {

    @Override
    public Result register(ExceptionClaimRegisterDTO dto) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: register(orderId={})",
                dto == null ? null : dto.getOrderId());
        return Result.error("服务降级，理赔登记失败");
    }

    @Override
    public Result page(Integer page, Integer pageSize, Long orderId, Integer status,
                       String responsibleParty, String exceptionType, Boolean overdue) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: page(orderId={})", orderId);
        return Result.error("服务降级，理赔分页查询失败");
    }

    @Override
    public Result export(Long orderId, Integer status, String responsibleParty,
                        String exceptionType, Boolean overdue) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: export(orderId={})", orderId);
        return Result.error("服务降级，理赔导出失败");
    }

    @Override
    public Result confirmResponsibility(Long id, ExceptionClaimConfirmDTO dto) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: confirmResponsibility(id={})", id);
        return Result.error("服务降级，理赔定责失败");
    }

    @Override
    public Result compensate(Long id, ExceptionClaimCompensateDTO dto) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: compensate(id={})", id);
        return Result.error("服务降级，理赔赔付失败");
    }

    @Override
    public Result cancel(Long id) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: cancel(id={})", id);
        return Result.error("服务降级，理赔取消失败");
    }

    @Override
    public Result monthDetail(String month, java.util.List<String> partyNames) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: monthDetail(month={})", month);
        return Result.error("服务降级，理赔月度明细获取失败");
    }
}
