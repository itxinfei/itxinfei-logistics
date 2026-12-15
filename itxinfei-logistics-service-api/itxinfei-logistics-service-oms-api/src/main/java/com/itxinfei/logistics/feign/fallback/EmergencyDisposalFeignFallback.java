package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.DTO.EmergencyDisposalCreateDTO;
import com.itxinfei.logistics.DTO.EmergencyDisposalQueryDTO;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.EmergencyDisposalFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 应急处置 Feign 熔断降级（《79》卡 H-7）
 *
 * <p>降级一律失败，绝不返回"假成功"：应急处置涉及证据留存，
 * 若面板提示已登记但实际没落库，事后追责就没有记录可查。</p>
 */
@Slf4j
@Component
public class EmergencyDisposalFeignFallback implements EmergencyDisposalFeign {

    @Override
    public Result create(EmergencyDisposalCreateDTO dto) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: emergency create({})", dto);
        return Result.error("服务降级，应急处置登记失败，请稍后重试");
    }

    @Override
    public Result page(EmergencyDisposalQueryDTO query) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: emergency page({})", query);
        return Result.error("服务降级，应急处置列表查询失败");
    }

    @Override
    public Result detail(Long id) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: emergency detail({})", id);
        return Result.error("服务降级，应急处置详情查询失败");
    }

    @Override
    public Result close(Long id, String handleRemark, Long handlerId, String handlerName) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: emergency close({})", id);
        return Result.error("服务降级，应急处置闭环失败，请稍后重试");
    }
}
